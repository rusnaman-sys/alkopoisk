package kz.naman.alkopoisk

import kz.naman.alkopoisk.core.City
import kz.naman.alkopoisk.core.Toimart
import kz.naman.alkopoisk.core.Search
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ToimartTest {
    @Test fun parsesOnlyAvailableLocalProducts() {
        fun card(title: String, store: String, attr: String = "") = """
          <a href="$store/product/item">$title</a>
          <div class="gradient-card"><img src="/img.jpg"><h3>$title</h3>
          <span class="font-bold">13 599&nbsp;₸</span><del>15 169 ₸</del>
          <button $attr>В корзину</button></div>"""
        val html = card("27 виски Jameson 0,7 л ст/бут./6", Toimart.home) +
            card("Водка", "https://example.org") + card("Ром", Toimart.home, "disabled")
        val o = Toimart.parse(html, Toimart.shelf).offers.single()
        assertEquals(13599, o.price)
        assertEquals(15169, o.oldPrice)
        assertEquals(0.7, o.volume)
        assertEquals("виски Jameson 0,7 л", o.title)
        assertTrue(Toimart in City.Almaty.stores)
    }
    @Test fun liveShelf() {
        if (System.getenv("TOIMART_CHECK") != "1") return
        runBlocking {
            val rows = Toimart.catalog()
            println("TOIMART " + rows.mapValues { it.value.size })
            println("TOIMART " + rows["whisky"]?.take(2))
            check(rows.values.sumOf { it.size } > 40 && rows["whisky"].orEmpty().isNotEmpty())
        }
    }
}