package kz.naman.alkopoisk

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kz.naman.alkopoisk.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Позиция корзины. В [product] лежат предложения всех магазинов на этот объём, [url] — какое из них выбрано. */
data class CartItem(val product: Product, val volume: Double?, val url: String, val qty: Int) {
    val offer: Offer = product.offers.first { it.url == url }
    val sum get() = offer.price * qty
    /** Лучшее предложение каждого магазина, от дешёвого к дорогому. */
    val choices: List<Offer> get() = product.offers.sortedBy { it.price }.distinctBy { it.store }
}

/** Готовый вариант: где взять весь набор и во сколько он обойдётся. */
data class Plan(val urls: List<String>, val stores: List<String>, val total: Int)

object Cart {
    /** Кладём предложение; [all] — что ещё нашлось рядом, из этого берём тот же напиток в других магазинах. */
    fun add(items: List<CartItem>, o: Offer, all: List<Offer>, product: Product? = null): List<CartItem> {
        if (items.any { it.url == o.url }) return change(items, o.url, 1)
        val p = product ?: Product(Products.name(o.title), setOf(Products.key(o.title)), o.image, emptyList(), Products.color(o.title), Products.taste(o.title))
        val same = all.filter { it.url == o.url || (o.volume != null && it.volume == o.volume && (product != null || Products.fits(p, it.title)) && sameBrand(o, it)) }
        return items + CartItem(p.copy(image = o.image ?: p.image, offers = (listOf(o) + same).distinctBy { it.url }), o.volume, o.url, 1)
    }

    /** Сиропы сравниваем по вкусу, но в корзине Monin сам на Barline не меняется. */
    private fun sameBrand(a: Offer, b: Offer) = !Syrup.isSyrup(a.title) || Syrup.brand(a.title) == Syrup.brand(b.title)

    fun change(items: List<CartItem>, url: String, by: Int) =
        items.map { if (it.url == url) it.copy(qty = (it.qty + by).coerceAtMost(99)) else it }.filter { it.qty > 0 }

    /** Меняем выбранные предложения; если две позиции сошлись на одном товаре, складываем их. */
    fun pick(items: List<CartItem>, urls: List<String>): List<CartItem> =
        items.zip(urls) { i, u -> i.copy(url = u) }.groupBy { it.url }.values.map { g -> g[0].copy(qty = g.sumOf { it.qty }) }

    private fun plan(items: List<CartItem>, picks: List<Offer>) =
        Plan(picks.map { it.url }, picks.map { it.store }.distinct(), items.zip(picks) { i, o -> i.qty * o.price }.sum())

    /** Каждый напиток там, где он дешевле. При равной цене остаёмся в уже выбранном магазине. */
    fun cheapest(items: List<CartItem>): Plan =
        plan(items, items.map { i -> i.choices.minWith(compareBy({ it.price }, { if (it.store == i.offer.store) 0 else 1 })) })

    /** Весь набор в одном магазине, самый дешёвый из возможных; null — ни у кого нет всего. */
    fun oneStore(items: List<CartItem>): Plan? = items.firstOrNull()?.choices.orEmpty().map { it.store }.mapNotNull { s ->
        val picks = items.map { i -> i.choices.firstOrNull { it.store == s } }
        if (null in picks) null else plan(items, picks.filterNotNull())
    }.minByOrNull { it.total }

    /** Магазин ответил: обновляем цены этого напитка. */
    fun refresh(i: CartItem, store: String, fresh: List<Offer>?): Pair<CartItem, Set<String>> {
        val (all, live) = mergeOffers(i.product.offers, store, fresh)
        return i.copy(product = i.product.copy(offers = all.filter { it.url == i.url || (i.volume != null && it.volume == i.volume && sameBrand(i.offer, it)) })) to live
    }

    fun text(items: List<CartItem>): String = items.groupBy { it.offer.store }.entries.joinToString("\n\n") { (s, l) ->
        "$s, ${money(l.sumOf { it.sum })}\n" + l.joinToString("\n") { "• ${it.offer.title}, ${it.qty} шт. × ${money(it.offer.price)}\n${it.url}" }
    } + "\n\nИтого: ${money(items.sumOf { it.sum })}"

    fun save(items: List<CartItem>): String = JSONArray(items.map {
        JSONObject().put("u", it.url).put("q", it.qty).put("p", CatalogJson.products(listOf(it.product))).apply { it.volume?.let { v -> put("v", v) } }
    }).toString()

    fun load(s: String): List<CartItem> = JSONArray(s).let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            CartItem(CatalogJson.products(o.getString("p")).first(), o.optDouble("v").takeIf { !it.isNaN() }, o.getString("u"), o.getInt("q"))
        }
    }
}

/** Свежие цены магазина поверх известных. Возвращает предложения и ссылки, подтверждённые сейчас. */
fun mergeOffers(offers: List<Offer>, store: String, fresh: List<Offer>?): Pair<List<Offer>, Set<String>> {
    val old = offers.filter { it.store == store }
    val known = old.associateBy { it.url }
    val got = fresh.orEmpty().map { o -> if (o.volume == null) o.copy(volume = known[o.url]?.volume) else o }
    val urls = got.map { it.url }.toSet()
    return offers.filter { it.store != store } + got + old.filter { it.url !in urls } to urls
}

data class CartState(
    val items: List<CartItem> = emptyList(), val open: Boolean = false, val refreshing: Boolean = false,
    /** Ссылки, цена которых подтверждена при последней проверке. */
    val live: Set<String> = emptySet(), val checked: Boolean = false,
    /** Магазин, в котором сейчас оформляем заказ. */
    val checkout: String? = null,
    val historyOpen: Boolean = false,
    val loadingHistory: Boolean = false,
    val purchases: List<Purchase> = emptyList(),
    val previousPrices: Map<String, Int> = emptyMap(),
    val historyError: String? = null,
) {
    val count get() = items.sumOf { it.qty }
    val total get() = items.sumOf { it.sum }
    val counts: Map<String, Int> = items.associate { it.url to it.qty }
}

class CartViewModel @JvmOverloads constructor(app: Application, city: City = City.now) : AndroidViewModel(app) {
    internal val file = File(app.filesDir, city.key("cart") + ".json")
    private val _state = MutableStateFlow(CartState(runCatching { Cart.load(file.readText()) }.getOrDefault(emptyList())))
    val state = _state.asStateFlow()
    private var job: Job? = null
    private val log = PurchaseLog(File(app.noBackupFilesDir, city.key("purchases")))
    private var reading: Job? = null

    fun history() {
        reading?.cancel()
        _state.update { it.copy(historyOpen = true, loadingHistory = true) }
        reading = viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) { log.read() }
            _state.update { it.copy(purchases = entries, loadingHistory = false) }
        }
    }

    fun hideHistory() {
        reading?.cancel()
        _state.update { it.copy(historyOpen = false, loadingHistory = false, purchases = emptyList()) }
    }

    fun repeatPurchase(p: Purchase) {
        hideHistory()
        edit { repeatItems(it, p) }
        _state.update { it.copy(previousPrices = p.items.associate { line -> line.url to line.offer.price }) }
        refresh()
    }

    fun removePurchase(p: Purchase) {
        if (log.delete(p)) _state.update { it.copy(purchases = it.purchases - p) }
        else _state.update { it.copy(historyError = "Не удалось удалить покупку.") }
    }

    /** Всё своё из этой модели, избранное добавляет вызывающий. */
    suspend fun backup(drinks: List<SavedDrink>) = Backup(_state.value.items, drinks, withContext(Dispatchers.IO) { log.read() })

    /** Дополняет корзину и историю из копии, имеющееся не меняет. Возвращает, сколько добавилось позиций и покупок. */
    suspend fun restore(b: Backup): Pair<Int, Int> {
        val bought = withContext(Dispatchers.IO) { log.restore(b.purchases) }
        val have = _state.value.items.map { it.url }.toSet()
        val new = b.cart.distinctBy { it.url }.filter { it.url !in have }
        if (new.isNotEmpty()) edit { it + new }
        if (_state.value.historyOpen) history()
        return new.size to bought
    }

    fun say(text: String) = _state.update { it.copy(historyError = text) }

    fun dismissError() = _state.update { it.copy(historyError = null) }

    private fun edit(f: (List<CartItem>) -> List<CartItem>) {
        _state.update { state ->
            val items = f(state.items)
            state.copy(items = items, previousPrices = state.previousPrices.filterKeys { url -> items.any { it.url == url } })
        }
        store()
    }

    @Synchronized private fun store() {
        val t = File(file.path + ".tmp")
        t.writeText(Cart.save(_state.value.items)); t.renameTo(file)
    }

    fun add(o: Offer, all: List<Offer>, p: Product? = null) = edit { Cart.add(it, o, all, p) }
    fun change(url: String, by: Int) = edit { Cart.change(it, url, by) }
    fun pick(urls: List<String>) = edit { if (it.size == urls.size) Cart.pick(it, urls) else it }
    fun clear() { job?.cancel(); edit { emptyList() }; close() }
    fun close() = _state.update { it.copy(open = false) }

    fun checkout(store: String) = _state.update { it.copy(checkout = store) }

    /** Вернулись из магазина. [done] — заказ оформлен, его напитки больше не нужны, кроме [left]: их магазин не принял. */
    fun checkoutDone(done: Boolean, left: Set<String> = emptySet()) {
        val s = _state.value.checkout
        _state.update { it.copy(checkout = null) }
        if (done && s != null) ordered(s, left)
    }

    fun ordered(store: String, left: Set<String> = emptySet()) {
        val purchased = _state.value.items.filter { it.offer.store == store && it.url !in left }
        if (purchased.isEmpty()) return
        try {
            log.save(purchased)
        } catch (_: Exception) {
            _state.update { it.copy(historyError = "Не удалось сохранить покупку. Товары остались в корзине.") }
            return
        }
        edit { it - purchased.toSet() }
    }

    /** Открыли корзину: цены могли устареть, проверяем каждую позицию вживую. */
    fun open() {
        _state.update { it.copy(open = true) }
        if (job?.isActive != true) refresh()
    }

    fun refresh() {
        job?.cancel()
        val todo = _state.value.items
        if (todo.isEmpty()) return
        _state.update { it.copy(refreshing = true, checked = false, live = emptySet()) }
        job = viewModelScope.launch {
            for (x in todo) {
                val p = x.product
                Search.all(Products.query(p), { o -> o.url == x.url || Products.fits(p, o.title) }) { s, r ->
                    _state.update { st ->
                        var live = st.live
                        // Количество и магазин могли поменять, пока шла проверка: ищем позицию по напитку и объёму
                        val items = st.items.map { i ->
                            if (i.product.keys != p.keys || i.volume != x.volume || (Syrup.isSyrup(x.offer.title) && Syrup.brand(i.offer.title) != Syrup.brand(x.offer.title))) i else Cart.refresh(i, s.name, r.getOrNull()).also { live = live + it.second }.first
                        }
                        st.copy(items = items, live = live)
                    }
                }
                store()
            }
            _state.update { it.copy(refreshing = false, checked = true) }
        }
    }
}
