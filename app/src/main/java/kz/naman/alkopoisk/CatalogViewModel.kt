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
class CatalogRepo(private val dir: File) {
    private val base = "https://raw.githubusercontent.com/rusnaman-sys/alkopoisk/catalog/"

    suspend fun index(): CatalogIndex = CatalogJson.index(get("index"))
    suspend fun products(id: String): List<Product> = get(id).let { withContext(Dispatchers.Default) { CatalogJson.products(it) } }

    private suspend fun get(name: String): String = withContext(Dispatchers.IO) {
        val f = File(dir, "$name.json")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < FRESH) return@withContext f.readText()
        try {
            Http.get("$base$name.json").also { dir.mkdirs(); val t = File(dir, "$name.tmp"); t.writeText(it); t.renameTo(f) }
        } catch (e: java.io.IOException) {
            if (f.exists()) f.readText() else throw e // без связи показываем сохранённый
        }
    }

    private companion object { const val FRESH = 3 * 3600_000L }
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
) {
    val updated: String? = index?.at?.let { a ->
        runCatching { DateTimeFormatter.ofPattern("d MMMM, HH:mm", Locale("ru")).withZone(ZoneId.systemDefault()).format(Instant.parse(a)) }.getOrNull()
    }
    val shownRows: List<ListRow> = rows.orEmpty().let { r ->
        val q = filter.trim().takeIf { it.isNotEmpty() }?.let(Text::parse)
        val f = if (q == null) r else r.filter { row -> Text.matches(row.product.name, q) || row.product.keys.any { Text.matches(it, q) } }
        when (sort) { ListSort.Popular -> f; ListSort.Cheap -> f.sortedBy { it.from }; ListSort.Name -> f.sortedBy { it.product.name.lowercase() } }
    }
}

class CatalogViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = CatalogRepo(File(app.filesDir, "catalog"))
    private val _state = MutableStateFlow(CatalogState())
    val state = _state.asStateFlow()
    private var listJob: Job? = null
    private var liveJob: Job? = null

    init { loadIndex() }

    fun loadIndex() {
        _state.update { it.copy(indexError = false) }
        viewModelScope.launch {
            try { val i = repo.index(); _state.update { it.copy(index = i) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.update { it.copy(indexError = true) } }
        }
    }

    fun open(c: Category) {
        listJob?.cancel()
        _state.update { it.copy(category = c, rows = null, listError = false, filter = "") }
        listJob = viewModelScope.launch {
            try {
                val p = repo.products(c.id)
                val rows = withContext(Dispatchers.Default) {
                    p.map { x -> val v = Search.commonVolume(x.offers); ListRow(x, v, x.offers.filter { v == null || it.volume == v }.minOf { it.price }) }
                }
                _state.update { it.copy(rows = rows) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.update { it.copy(listError = true) } }
        }
    }

    fun filter(s: String) = _state.update { it.copy(filter = s) }
    fun sort(s: ListSort) = _state.update { it.copy(sort = s) }
    private fun product(f: (ProductState) -> ProductState) = _state.update { s -> s.copy(product = s.product?.let(f)) }
    fun volume(v: Double?) = product { it.copy(pickedVolume = v, volumeTouched = true) }
    fun byLitre(b: Boolean) = product { it.copy(byLitre = b) }

    /** Сразу показываем цены каталога и тут же перепроверяем их в магазинах. */
    fun open(p: Product) {
        liveJob?.cancel()
        val q = Products.query(p)
        _state.update { it.copy(product = ProductState(p, p.offers, Search.stores.map { s -> StoreStatus(s.name, s.humanUrl(q.searches.first()), null) })) }
        liveJob = viewModelScope.launch {
            Search.all(q, { Products.fits(p, it.title) }) { store, r ->
                product { st -> if (st.product != p) st else st.merge(store.name, r.getOrNull()) }
            }
        }
    }

    /** true, если было куда вернуться внутри каталога. */
    fun back(): Boolean {
        val s = _state.value
        when {
            s.product != null -> { liveJob?.cancel(); _state.update { it.copy(product = null) } }
            s.category != null -> { listJob?.cancel(); _state.update { it.copy(category = null, rows = null, filter = "") } }
            else -> return false
        }
        return true
    }
}

/** Ответ магазина: свежие цены заменяют каталожные, а чего магазин в поиске не показал, остаётся с пометкой каталога. */
fun ProductState.merge(store: String, fresh: List<Offer>?): ProductState {
    val old = offers.filter { it.store == store }
    val known = old.associateBy { it.url }
    val got = fresh.orEmpty().map { o -> if (o.volume == null) o.copy(volume = known[o.url]?.volume) else o }
    val urls = got.map { it.url }.toSet()
    val all = offers.filter { it.store != store } + got + old.filter { it.url !in urls }
    return copy(
        offers = all, live = live + urls,
        stores = stores.map { if (it.name == store) it.copy(found = if (fresh == null) -1 else all.count { o -> o.store == store }) else it },
    )
}
