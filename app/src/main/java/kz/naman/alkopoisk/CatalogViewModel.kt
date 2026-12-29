package kz.naman.alkopoisk

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kz.naman.alkopoisk.core.*
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Каталог раз в сутки готовит GitHub (модуль catalog), приложение его скачивает и держит копию на телефоне. */
class CatalogRepo(private val dir: File, city: City = City.now) {
    constructor(c: android.content.Context, city: City = City.now) : this(File(c.filesDir, city.key("catalog")), city)
    private val base = "https://raw.githubusercontent.com/rusnaman-sys/alkopoisk/catalog/" + city.folder

    /** Каталог, сохранённый на телефоне: его показываем сразу, не дожидаясь сети. */
    suspend fun savedIndex(): CatalogIndex? = withContext(Dispatchers.IO) { runCatching { CatalogJson.index(File(dir, "index.json").readText()) }.getOrNull() }

    suspend fun freshIndex(): CatalogIndex = withContext(Dispatchers.IO) {
        val s = Http.get("${base}index.json?t=${System.currentTimeMillis() / 60_000}")
        CatalogJson.index(s).also { save("index.json", s) }
    }

    /** Раздел качаем заново, только если каталог с тех пор пересобрали ([at] — время сборки). */
    suspend fun products(id: String, at: String): List<Product> = withContext(Dispatchers.IO) { CatalogJson.products(file(id, at)) }

    private suspend fun file(id: String, at: String): String {
        val f = File(dir, "$id.json"); val mark = File(dir, "$id.at")
        return if (f.exists() && mark.exists() && mark.readText() == at) f.readText() else try {
            Http.get("$base$id.json?t=${java.net.URLEncoder.encode(at, "UTF-8")}").also { save("$id.json", it); save("$id.at", at) }
        } catch (e: java.io.IOException) {
            if (f.exists()) f.readText() else throw e // без связи показываем сохранённый
        }
    }

    suspend fun deals(at: String): List<Deal> = withContext(Dispatchers.IO) { Deals.load(file("deals", at)) }

    /** Свежая цена каждого предложения каталога: ссылка → тенге. */
    suspend fun latest(at: String): Map<String, Int> = withContext(Dispatchers.IO) {
        org.json.JSONObject(Http.get("${base}latest.json?t=${java.net.URLEncoder.encode(at, "UTF-8")}")).let { j -> j.keys().asSequence().associateWith(j::getInt) }
    }

    private fun save(name: String, text: String) {
        dir.mkdirs()
        val t = File(dir, "$name.tmp"); t.writeText(text); t.renameTo(File(dir, name))
    }
}

enum class ListSort(val title: String) { Popular("Где больше магазинов"), Cheap("Дешевле"), Name("По имени") }

/** Строка списка: напиток, его ходовой объём и лучшая цена за этот объём. */
data class ListRow(val product: Product, val volume: Double?, val from: Int)

data class ProductState(
    val product: Product, val offers: List<Offer>, val stores: List<StoreStatus>,
    /** Ссылки, цена которых проверена сейчас, а не взята из каталога. */
    val live: Set<String> = emptySet(),
    val pickedVolume: Double? = null, val volumeTouched: Boolean = false, val byLitre: Boolean = false,
) {
    val loading get() = stores.any { it.found == null }
    val volume: Double? = if (volumeTouched) pickedVolume else Search.commonVolume(offers)
    val volumes = offers.mapNotNull { it.volume }.groupingBy { it }.eachCount().toList().sortedWith(compareBy({ -it.second }, { it.first }))
    val shown = offers.filter { volume == null || it.volume == volume }.let { l -> if (byLitre) l.sortedBy { it.perLitre ?: Int.MAX_VALUE } else l.sortedBy { it.price } }
}

data class CatalogState(
    val index: CatalogIndex? = null, val indexError: Boolean = false,
    val category: Category? = null, val rows: List<ListRow>? = null, val listError: Boolean = false,
    val filter: String = "", val sort: ListSort = ListSort.Popular,
    val product: ProductState? = null,
    val dealsOpen: Boolean = false, val deals: List<Deal>? = null, val dealsError: Boolean = false, val dealsCategory: String? = null,
) {
    val shownDeals: List<Deal> = deals.orEmpty().filter { dealsCategory == null || it.category == dealsCategory }
    val updated: String? = index?.at?.let { a ->
        runCatching { DateTimeFormatter.ofPattern("d MMMM, HH:mm", Locale("ru")).withZone(ZoneId.systemDefault()).format(Instant.parse(a)) }.getOrNull()
    }
    val shownRows: List<ListRow> = rows.orEmpty().let { r ->
        val q = filter.trim().takeIf { it.isNotEmpty() }?.let(Text::parse)
        val f = if (q == null) r else if (category?.id == "syrup") r.filter { row -> row.product.offers.any { Syrup.matches(it.title, filter) } }
            else r.filter { row -> Text.matches(row.product.name, q) || row.product.keys.any { Text.matches(it, q) } }
        when (sort) { ListSort.Popular -> f; ListSort.Cheap -> f.sortedBy { it.from }; ListSort.Name -> f.sortedBy { it.product.name.lowercase() } }
    }
}

class CatalogViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = CatalogRepo(app)
    private val _state = MutableStateFlow(CatalogState())
    val state = _state.asStateFlow()
    private var listJob: Job? = null
    private var liveJob: Job? = null

    private var indexJob: Job? = null

    /** При каждом открытии приложения: сначала сохранённый каталог, затем проверяем, нет ли нового. */
    fun loadIndex() {
        if (indexJob?.isActive == true) return
        _state.update { it.copy(indexError = false) }
        indexJob = viewModelScope.launch {
            if (_state.value.index == null) repo.savedIndex()?.let { i -> _state.update { it.copy(index = i) } }
            try { val i = repo.freshIndex(); _state.update { it.copy(index = i) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.update { it.copy(indexError = it.index == null) } }
        }
    }

    fun open(c: Category) {
        listJob?.cancel()
        _state.update { it.copy(category = c, rows = null, listError = false, filter = "") }
        listJob = viewModelScope.launch {
            try {
                val p = repo.products(c.id, _state.value.index?.at.orEmpty())
                val rows = withContext(Dispatchers.Default) {
                    p.map { x -> val v = Search.commonVolume(x.offers); ListRow(x, v, x.offers.filter { v == null || it.volume == v }.minOf { it.price }) }
                }
                _state.update { it.copy(rows = rows) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.update { it.copy(listError = true) } }
        }
    }

    fun openDeals() {
        listJob?.cancel()
        _state.update { it.copy(dealsOpen = true, deals = null, dealsError = false, dealsCategory = null) }
        listJob = viewModelScope.launch {
            try { val d = repo.deals(_state.value.index?.at.orEmpty()); _state.update { it.copy(deals = d) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.update { it.copy(dealsError = true) } }
        }
    }

    fun dealsCategory(id: String?) = _state.update { it.copy(dealsCategory = id) }
    fun openDeal(d: Deal) { open(d.product); volume(d.offer.volume) }

    fun filter(s: String) = _state.update { it.copy(filter = s) }
    fun sort(s: ListSort) = _state.update { it.copy(sort = s) }
    private fun product(f: (ProductState) -> ProductState) = _state.update { s -> s.copy(product = s.product?.let(f)) }
    fun volume(v: Double?) = product { it.copy(pickedVolume = v, volumeTouched = true) }
    fun byLitre(b: Boolean) = product { it.copy(byLitre = b) }

    /** Сразу показываем цены каталога и тут же перепроверяем их в магазинах. */
    fun open(p: Product) = openProduct(p, null)

    fun openBottle(hit: BottleMatch) {
        val p = hit.product
        openProduct(p.copy(offers = p.offers.filter(hit::includes)), hit)
        volume(hit.volume)
    }

    private fun openProduct(p: Product, hit: BottleMatch?) {
        liveJob?.cancel()
        val q = Products.query(p)
        _state.update { it.copy(product = ProductState(p, p.offers, Search.storesFor(q).map { s -> StoreStatus(s.name, s.humanUrl(q.searches.first()), null) })) }
        liveJob = viewModelScope.launch {
            Search.all(q, { Products.fits(p, it.title) && hit?.includes(it) != false }) { store, r ->
                product { st -> if (st.product != p) st else st.merge(store.name, r.getOrNull()) }
            }
        }
    }

    /** true, если было куда вернуться внутри каталога. */
    fun back(): Boolean {
        val s = _state.value
        when {
            s.product != null -> { liveJob?.cancel(); _state.update { it.copy(product = null) } }
            s.dealsOpen -> { listJob?.cancel(); _state.update { it.copy(dealsOpen = false, deals = null) } }
            s.category != null -> { listJob?.cancel(); _state.update { it.copy(category = null, rows = null, filter = "") } }
            else -> return false
        }
        return true
    }
}

/** Ответ магазина: свежие цены заменяют каталожные, а чего магазин в поиске не показал, остаётся с пометкой каталога. */
fun ProductState.merge(store: String, fresh: List<Offer>?): ProductState {
    val (all, urls) = mergeOffers(offers, store, fresh)
    return copy(
        offers = all, live = live + urls,
        stores = stores.map { if (it.name == store) it.copy(found = if (fresh == null) -1 else all.count { o -> o.store == store }) else it },
    )
}
