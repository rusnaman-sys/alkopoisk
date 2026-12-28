package kz.naman.alkopoisk.core

import org.json.JSONArray
import org.json.JSONObject

/** Чем подтверждена скидка: прежней ценой, которую мы сами видели, или ценами других магазинов. */
enum class Proof { History, Market }

/** Проверенная акция. [usual] — честная цена для сравнения, а не та, что магазин зачеркнул. [shops] — сколько других магазинов сравнили. */
data class Deal(val category: String, val product: Product, val url: String, val usual: Int, val proof: Proof, val shops: Int = 0) {
    val offer: Offer = product.offers.first { it.url == url }
    val saved get() = usual - offer.price
    val percent get() = Math.round(saved * 100f / usual)
}

/** Цены по дням. Храним только изменения: день (от 1970 года) и новую цену. */
class PriceHistory(json: String? = null) {
    private class Track(var seen: Int, val points: MutableList<Pair<Int, Int>>)
    private val tracks = HashMap<String, Track>()

    init {
        if (json != null) JSONObject(json).let { j ->
            for (u in j.keys()) j.getJSONArray(u).let { a ->
                tracks[u] = Track(a.getInt(0), (1 until a.length() step 2).map { a.getInt(it) to a.getInt(it + 1) }.toMutableList())
            }
        }
    }

    fun record(url: String, price: Int, day: Int) {
        val t = tracks.getOrPut(url) { Track(day, mutableListOf()) }
        t.seen = day
        if (t.points.lastOrNull()?.first == day) t.points.removeAt(t.points.lastIndex) // каталог пересобрали в тот же день
        if (t.points.lastOrNull()?.second != price) t.points += day to price
    }

    /** Сколько дней держится нынешняя цена. */
    fun age(url: String, day: Int): Int = tracks[url]?.points?.lastOrNull()?.let { day - it.first } ?: 0

    /** Обычная цена до нынешней: та, что держалась дольше других за 30 дней (медиана по дням). null — видели её меньше трёх дней. */
    fun usual(url: String): Int? {
        val p = tracks[url]?.points ?: return null
        if (p.size < 2) return null
        val end = p.last().first; val from = end - WINDOW
        val held = (0 until p.lastIndex).map { i -> p[i].second to (p[i + 1].first - maxOf(p[i].first, from)) }.filter { it.second > 0 }.sortedBy { it.first }
        val days = held.sumOf { it.second }
        if (days < 3) return null
        var sum = 0
        return held.first { sum += it.second; sum * 2 >= days }.first
    }

    fun save(day: Int): String = JSONObject().apply {
        for ((u, t) in tracks) if (day - t.seen <= KEEP) {
            val old = t.points.indexOfLast { day - it.first > KEEP }.coerceAtLeast(0)
            put(u, JSONArray().put(t.seen).apply { t.points.drop(old).forEach { put(it.first).put(it.second) } })
        }
    }.toString()

    companion object { const val WINDOW = 30; private const val KEEP = 120 }
}

object Deals {
    /** Меньше пяти процентов и ста тенге — не акция. */
    private fun worth(price: Int, usual: Int) = price <= usual * .95 && usual - price >= 100

    /**
     * Зачёркнутой цене магазина не верим, нужно подтверждение:
     * 1. мы сами видели прежнюю цену, и нынешняя заметно ниже обычной;
     * 2. прежней цены ещё не видели, но магазин объявил скидку, и дешевле этот напиток нигде не продают.
     * Цена, что держится дольше месяца, уже обычная, а не акционная.
     */
    fun check(category: String, p: Product, o: Offer, history: PriceHistory, day: Int): Deal? {
        if (history.age(o.url, day) > PriceHistory.WINDOW) return null
        val near = p.offers.filter { it.volume == o.volume && o.volume != null && it.store != o.store && sameBrand(o, it) }
        val shown = { p.copy(offers = (listOf(o) + near).distinctBy { it.url }, image = o.image ?: p.image) }
        val others = near.groupBy { it.store }.values.map { l -> l.minOf { it.price } }.sorted()
        history.usual(o.url)?.let { u -> return if (worth(o.price, u)) Deal(category, shown(), o.url, u, Proof.History, others.size) else null }
        val old = o.oldPrice ?: return null
        if (others.isEmpty() || o.price > others.first()) return null
        val market = others[(others.size - 1) / 2]
        if (market > o.price * 2.5) return null // похоже, под одним именем разные товары
        val u = minOf(old, market)
        return if (worth(o.price, u)) Deal(category, shown(), o.url, u, Proof.Market, others.size) else null
    }

    fun find(catalog: Map<String, List<Product>>, history: PriceHistory, day: Int): List<Deal> =
        catalog.flatMap { (c, l) -> l.flatMap { p -> p.offers.mapNotNull { check(c, p, it, history, day) } } }
            .distinctBy { it.url }.sortedByDescending { it.percent }

    private fun sameBrand(a: Offer, b: Offer) = !Syrup.isSyrup(a.title) || Syrup.brand(a.title) == Syrup.brand(b.title)

    fun save(l: List<Deal>): String = JSONArray(l.map {
        JSONObject().put("c", it.category).put("u", it.url).put("r", it.usual).put("w", it.proof.name).put("n", it.shops).put("p", JSONArray(CatalogJson.products(listOf(it.product))))
    }).toString()

    /** Запись, которую эта версия не понимает, пропускаем. */
    fun load(s: String): List<Deal> = JSONArray(s).let { a ->
        (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                Deal(o.getString("c"), CatalogJson.products(o.getJSONArray("p").toString()).single(), o.getString("u"), o.getInt("r"), Proof.valueOf(o.getString("w")), o.optInt("n"))
            }.getOrNull()
        }
    }
}

/**
 * Следит за ценой одного предложения из избранного и решает, пора ли сообщать.
 * [ref] — цена, от которой считаем. Мелкие снижения копятся. Повышение принимаем, только если оно продержалось две недели:
 * иначе магазин мог бы поднять цену на день и «снизить» обратно.
 */
data class Watch(val ref: Int, val upSince: Int = 0, val upMin: Int = 0) {
    /** Новое состояние и снижение в тенге, если о нём стоит сообщить, иначе 0. */
    fun next(price: Int, day: Int): Pair<Watch, Int> = when {
        price > ref -> {
            val w = if (upSince == 0) Watch(ref, day, price) else copy(upMin = minOf(upMin, price))
            (if (day - w.upSince >= 14) Watch(w.upMin).let { if (price > it.ref) it.copy(upSince = day, upMin = price) else it } else w) to 0
        }
        ref - price > MIN_DROP -> Watch(price) to ref - price
        else -> Watch(ref) to 0
    }

    companion object { const val MIN_DROP = 1000 }
}
