package kz.naman.alkopoisk

import kotlinx.coroutines.runBlocking
import kz.naman.alkopoisk.core.*
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AboutTest {
    @Test fun elitalco() {
        val a = Abouts.parse("Elitalco", """<div class="parameter-table-box"><table><tr><th>Артикул:</th><td>1</td></tr><tr><th>Регион: </th><td><a>Сша</a> , <a>Теннесси</a></td></tr>
            <tr><th>Крепость: </th><td>40</td></tr></table></div><div class="product-description"><h4>Вкус </h4> Мягкий, с карамелью и ванилью.<h4>Купить</h4>Купить виски с доставкой в Алматы
            </div>""", "Виски Jack Daniel's")
        assertEquals(listOf("Страна" to "США, Теннесси", "Крепость" to "40%"), a.facts)
        assertEquals(listOf(Para("Вкус", "Мягкий, с карамелью и ванилью.")), a.text) // реклама отброшена
    }

    @Test fun xo() {
        val a = Abouts.parse("XO", """{"product":{"short_description":"<div><p><strong>Вкус</strong></p><p>Мягкий и дымный.</p></div>","description":"<p>Виски <b>Jack</b> &mdash; напиток с богатой историей.</p>",
            "properties":[{"id":1,"title":"Страна производства"},{"id":2,"title":"Литраж"}],"characteristics":[{"property_id":1,"title":"США"},{"property_id":2,"title":"0,7"}]}}""", "x")
        assertEquals(listOf("Страна" to "США"), a.facts)
        assertEquals(listOf(Para("Вкус", "Мягкий и дымный."), Para(null, "Виски Jack — напиток с богатой историей.")), a.text)
    }

    @Test fun nothing() {
        assertEquals("Сироп 1883, вкус: брауни. Добавляют в кофе, коктейли, лимонады и десерты.", Abouts.general("Сироп 1883 Maison Routin Брауни (Brownie), 1 л, стекло"))
        assertTrue(Abouts.general("Ром Bacardi").startsWith("Ром")); assertTrue(Abouts.general("Виски бурбон Jim Beam").startsWith("Бурбон"))
    }

    /** По карточке из каждого магазина: у всех что-то должно найтись. */
    @Test fun live() = runBlocking {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        for (l in java.io.File("/tmp/k/about.txt").takeIf { it.exists() }?.readLines().orEmpty()) {
            val (s, t, u) = l.split('\t')
            val a = Abouts.load(listOf(Offer(s, t, 1, null, null, u, null)))
            println("ABOUT ## $s | $t | ${a.source}\nABOUT    ${a.facts}\nABOUT    " + a.text.joinToString(" ¶ ") { (it.title?.let { h -> "[$h] " } ?: "") + it.text }.take(700))
        }
    }
}
