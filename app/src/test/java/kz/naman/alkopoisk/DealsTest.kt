package kz.naman.alkopoisk

import kz.naman.alkopoisk.core.*
import org.junit.Assert.*
import org.junit.Test

class DealsTest {
    private fun o(store: String, price: Int, old: Int? = null, v: Double? = .7) = Offer(store, "Виски Jameson 0,7 л", price, old, v, "https://$store", null)
    private fun p(vararg l: Offer) = Product("Jameson", setOf("jameson"), null, l.toList())
    private fun history(url: String, vararg days: Pair<Int, Int>) = PriceHistory().apply {
        days.toList().zipWithNext { (d, p), (e, _) -> (d until e).forEach { record(url, p, it) } }; days.last().let { (d, p) -> record(url, p, d) }
    }
    private fun check(p: Product, h: PriceHistory = PriceHistory(), day: Int = 100) = Deals.check("whisky", p, p.offers[0], h, day)

    /** Пока истории нет, зачёркнутую цену подтверждают другие магазины, и выгоду считаем от меньшей из цен. */
    @Test fun marketProof() {
        val d = check(p(o("a", 8000, 15000), o("b", 10000), o("c", 11000)))!!
        assertEquals(10000, d.usual); assertEquals(20, d.percent); assertEquals(Proof.Market, d.proof)
        assertNull(check(p(o("a", 8000, 15000)))) // сравнить не с кем
        assertNull(check(p(o("a", 8000, 15000), o("b", 7900)))) // у соседа дешевле
        assertNull(check(p(o("a", 8000), o("b", 10000)))) // просто дешёвый магазин, скидку не объявлял
        assertNull(check(p(o("a", 8000, 15000), o("b", 10000, v = 1.0)))) // другой объём
        assertNull(check(p(o("a", 3000, 15000), o("b", 10000)))) // слишком дёшево: разные товары
    }

    @Test fun historyProof() {
        assertEquals(10000, check(p(o("a", 8000)), history("https://a", 80 to 10000, 99 to 8000))!!.usual) // скидку заметили сами
        assertNull(check(p(o("a", 8000, 15000), o("b", 9500)), history("https://a", 80 to 8000, 95 to 12000, 99 to 8000))) // подняли на четыре дня и «снизили»
        assertNull(check(p(o("a", 8000, 15000), o("b", 9500)), history("https://a", 80 to 7000, 99 to 8000))) // на деле подорожал
        assertNull(check(p(o("a", 8000, 15000), o("b", 9500)), history("https://a", 60 to 8000, 100 to 8000))) // вечная «скидка»
    }

    @Test fun historySurvivesSaving() {
        val h = history("u", 80 to 10000, 99 to 8000); h.record("u", 9000, 99); h.record("gone", 5, -100)
        val s = h.save(100); val r = PriceHistory(s)
        assertEquals(10000, r.usual("u")); assertEquals(1, r.age("u", 100)); assertFalse("gone" in s)
        val d = listOf(check(p(o("a", 8000, 15000), o("b", 10000)))!!)
        assertEquals(d, Deals.load(Deals.save(d)))
    }

    @Test fun watchCountsOnlyRealDrops() {
        fun run(vararg prices: Int) = prices.foldIndexed(Watch(10000) to emptyList<Int>()) { day, (w, l), p -> w.next(p, day + 1).let { (n, by) -> n to l + by } }.second
        assertEquals(listOf(0), run(9000)) // ровно 1000 — мало, нужно больше
        assertEquals(listOf(1001, 0), run(8999, 8999)) // об одном снижении говорим один раз
        assertEquals(listOf(0, 1200), run(9400, 8800)) // мелкие складываются
        assertEquals(listOf(0, 0), run(12000, 10500)) // подняли на день и «снизили»
        assertEquals(1500, run(*IntArray(16) { 12000 }, 10500).last()) // новая цена прижилась, снижение настоящее
    }

    @Test fun oneMessagePerDrink() {
        val a = o("XO", 10000); val b = o("Magnum", 11000)
        val row = SavedDrink(Cart.add(emptyList(), a, listOf(a, b), p(a, b)).single(), 10000)
        val (w, none) = PriceWatch.compare(listOf(row), mapOf(a.url to 10000, b.url to 11000), emptyMap(), 1)
        assertTrue(none.isEmpty())
        val d = PriceWatch.compare(listOf(row), mapOf(a.url to 8800, b.url to 9000), w, 2).second.single()
        assertEquals("Magnum", d.store); assertEquals(2000, d.by); assertEquals("XO" to 8800, d.better)
        assertTrue(PriceWatch.compare(listOf(row), emptyMap(), w, 2).let { it.second.isEmpty() && it.first == w }) // магазин выпал из каталога
    }

    @Test fun keepsStoreThatWentSilent() {
        fun l(store: String, n: Int) = List(n) { o(store, 1000).copy(url = "$store$it") }
        val now = java.time.Instant.parse("2026-12-29T07:00:00Z"); val day = java.time.Duration.ofDays(1)
        val old = mapOf("wine" to l("a", 100) + l("b", 100) + l("c", 5), "beer" to l("d", 20))
        val got = mapOf("wine" to l("a", 80) + l("b", 40))
        assertEquals(setOf("b", "d"), keep(old, got, emptyMap(), now))
        assertEquals(setOf("d"), keep(old, got, mapOf("b" to now - day.multipliedBy(4), "d" to now - day), now))
    }
}
