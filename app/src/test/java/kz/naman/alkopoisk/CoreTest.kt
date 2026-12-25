package kz.naman.alkopoisk

import kotlinx.coroutines.runBlocking
import kz.naman.alkopoisk.core.*
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test

class CoreTest {
    @Test fun volumes() {
        mapOf("Виски Jameson 0,5 л." to .5, "Виски Jameson 50 мл." to .05, "Jameson Irish Whiskey 40% (0,7L)" to .7,
            "Виски Jameson 1L" to 1.0, "Jameson Irish Whiskey 1" to 1.0, "Виски Jameson Crested 40% 0,7" to .7,
            "Виски Jack Daniel’s 0.70L" to .7, "Водка FINLANDIA 1,75 л." to 1.75, "Jameson Original 4,5 L" to 4.5,
            "Chivas Regal 12 yo 4,5 литра" to 4.5, "Chivas Regal 18" to null, "Виски Talisker 10 YO 45,8%" to null)
            .forEach { (t, v) -> assertEquals(t, v, Text.volume(t)) }
    }
    @Test fun release() {
        val r = Updater.parse("""{"tag_name":"v1.0.12","assets":[{"name":"alkopoisk.apk","size":5,"browser_download_url":"https://x/a.apk"}]}""")!!
        assertEquals(12, r.code); assertEquals("1.0.12", r.version)
    }
    @Test fun query() {
        val q = Text.parse("виски Джек Дэниэлс 0,7")
        assertEquals(.7, q.volume!!, 0.0)
        assertTrue(q.searches.toString(), "jack daniels" in q.searches && "daniel" in q.searches)
        assertTrue(Text.matches("Виски Jack Daniel’s Honey 0.70L", q))
        assertTrue(Text.matches("Виски Jack Daniel&rsquo;s 1.0L", q))
        assertFalse(Text.matches("Виски Jim Beam", q))
        assertFalse(Text.matches("Chivas Regal 18", Text.parse("chivas 12")))
        assertTrue(Text.matches("Ликер Jägermeister 1 л", Text.parse("егермейстер")))
        assertTrue(Text.matches("Коньяк Hennessy V.S.O.P. 0,7", Text.parse("хеннесси vsop")))
        assertFalse(Text.matches("Коньяк Hennessy V.S.O.P. 0,7", Text.parse("hennessy vs")))
        assertTrue(Text.matches("Водка Белуга", Text.parse("beluga")))
    }
    @Test fun champagneVolumes() {
        val m = Champagne.volumes("""<div class="has-volume"><a data-prodid="541">0,5</a></div><div class="has-volume"><a data-prodid="542"> 1 L </a></div>""")
        assertEquals(.5, m["https://champagne.kz/product/?product=541"]!!, 0.0)
        assertEquals(1.0, m["https://champagne.kz/product/?product=542"]!!, 0.0)
    }
    /** Живая проверка магазинов: gradle testDebugUnitTest -Dlive="jameson;absolut 0.7" */
    @Test fun live() = runBlocking {
        val qs = System.getProperty("live").orEmpty().let { if (it == "file") java.io.File("/tmp/live.txt").readText() else it }.split(';').filter { it.isNotBlank() }
        Assume.assumeTrue(qs.isNotEmpty())
        for (s in qs) {
            val q = Text.parse(s); val t0 = System.currentTimeMillis()
            println("\n##### $s -> ${q.searches}")
            val all = java.util.Collections.synchronizedList(ArrayList<Offer>())
            Search.all(q) { st, r -> println("${st.name}: ${r.fold({ "${it.size}" }, { "FAIL $it" })} ${System.currentTimeMillis() - t0}ms"); all += r.getOrDefault(emptyList()) }
            val v = q.volume ?: Search.commonVolume(all)
            println("объём $v; без объёма: ${all.filter { it.volume == null }.map { it.store + ":" + it.title }.take(6)}; без фото: ${all.count { it.image.isNullOrBlank() }}")
            all.filter { it.volume == v }.sortedBy { it.price }.take(12).forEach { println("  ${it.price} (${it.oldPrice}) ${it.store} | ${it.title} | ${it.url}") }
        }
    }
}
