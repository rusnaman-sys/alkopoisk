package kz.naman.alkopoisk

import android.app.Application
import android.app.NotificationManager
import android.Manifest
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kz.naman.alkopoisk.core.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CityTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun offer(n: String, store: String = "XO") = Offer(store, "Виски $n 0,7 л", 10900, null, .7, "https://x.kz/$n", null)
    @Before fun start() { CityPref.save(app, City.Almaty); app.getSharedPreferences("intro_install", 0).edit().putBoolean("opened", true).commit() }
    @After fun back() { City.now = City.Almaty }

    @Test fun oldDataStaysInAlmaty() {
        assertEquals("cart", City.Almaty.key("cart")); assertEquals("", City.Almaty.folder)
        assertEquals("cart-astana", City.Astana.key("cart")); assertEquals("astana/", City.Astana.folder)
        CartViewModel(app).add(offer("Jameson"), emptyList())
        CityPref.save(app, City.Astana)
        assertTrue(CartViewModel(app).state.value.items.isEmpty()); assertTrue(DrinksViewModel(app).state.value.rows.isEmpty())
        CartViewModel(app).add(offer("Bushmills"), emptyList())
        CityPref.save(app, City.Almaty)
        assertEquals("https://x.kz/Jameson", CartViewModel(app).state.value.items.single().url)
        assertTrue(City.Astana.stores.none { it in City.Almaty.stores })
    }

    @Test fun checkoutFollowsCity() {
        assertEquals("https://newxo.kz/", Checkout.of("XO")!!.home)
        City.now = City.Astana
        assertEquals("https://astana.xo.kz/", Checkout.of("XO")!!.home)
        assertTrue("32300" in Checkout.of("AlmaWine")!!.cookie!!); assertNull(Checkout.of("Elitalco"))
    }

    @Test fun backupHoldsAllCities() = runBlocking {
        val a = Backup(Cart.add(emptyList(), offer("Jameson"), emptyList()), emptyList(), emptyList())
        val b = Backup(Cart.add(emptyList(), offer("Bushmills"), emptyList()), emptyList(), emptyList())
        val all = mapOf(City.Almaty to a, City.Astana to b)
        assertEquals(all, Backup.readAll(Backup.write(all)))
        assertEquals(mapOf(City.Almaty to a), Backup.readAll(a.write())) // копия, сделанная до городов
        assertNull(Backup.readAll("{}"))
    }

    /** Нажали на уведомление о цене в Астане, а открыта Алматы: приложение само переключает город. */
    @Test fun notificationSwitchesCity() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        PriceWatch.notify(app, listOf(Drop("Виски", "XO", 8800, 1200)), City.Astana)
        val n = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals("Астана", n.extras.getCharSequence("android.subText").toString())
        val i: Intent = shadowOf(n.contentIntent).savedIntent
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
            s.onActivity { shadowOf(android.os.Looper.getMainLooper()).idle(); MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).apply { isAccessible = true }.invoke(it, i) }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            s.onActivity { assertEquals(City.Astana, City.now) }
            assertEquals(City.Astana, CityPref.load(app))
        }
    }

    @Test fun cantinaCards() {
        fun card(t: String, left: String, price: String) = """<div class="product-item-container"><span class="product-item-image-original" style="background-image: url('/upload/a.jpg');"></span><div class="product-item-title"><a href="/catalog/alkogol/${t.hashCode()}/">$t</a></div>
            <span class="product-item-price-old">$price тг.</span><span class="product-item-price-current">$price тг.</span><span class="product-item-quantity">$left</span></div>"""
        val l = Cantina.parse(card("Вино кр/сух Legendar Malbek 0.75 л 1/6 с/б", "8 бут.", "7 500") + card("CRU LERMONT,100% Saperavi, КРАСНОЕ, сухое, 13,0%, 0,75, 2016", "3 бут.", "6 100") + card("Водка X 0.5L", "0 бут.", "8 700"), Cantina.home).offers
        assertEquals(listOf("Вино красное сух Legendar Malbek 0.75 л", "CRU LERMONT,100% Saperavi, КРАСНОЕ, сухое, 13,0%, 0,75, 2016"), l.map { it.title })
        assertEquals(listOf(.75, .75), l.map { it.volume }); assertEquals(7500, l[0].price); assertNull(l[0].oldPrice); assertEquals("https://cantina.kz/upload/a.jpg", l[0].image)
        assertEquals("wine", Cantina.section(l[1].title)); assertNull(Cantina.section("Вода минеральная Набеглави 0,5л")); assertEquals("sparkling", Cantina.section("Вино белое игристое сухое Myscat"))
    }

    /** Каждый город собран целиком: магазины не повторяются, копия Android знает его файлы. */
    @Test fun everyCityIsComplete() {
        val xml = java.io.File("src/main/res/xml/backup_old.xml").readText()
        for (c in City.entries) {
            assertTrue(c.title, c.stores.isNotEmpty() && c.syrupStores.isNotEmpty()); assertEquals(c.stores.size, c.stores.map { it.name }.toSet().size)
            assertTrue(c.title, c.key("cart") + ".json" in xml && c.key("favorite_drinks") + ".xml" in xml)
            c.stores.filterIsInstance<KaspiStore>().forEach { assertTrue(it.file.endsWith(".json")) }
        }
    }

    @Test fun produktoffAndDorbaCards() {
        fun x(n: Int) = """<div data-offer="{Amount: $n, RoundedPrice: 24200, OfferId: 1}"><a class="products-view-name-link" href="https://produktoff.kz/products/a$n">Виски Bell*s Spiced 0.7</a></div>"""
        val p = Produktoff.parse(x(0) + x(3), Produktoff.home).offers.single(); assertEquals("Виски Bell's Spiced 0.7", p.title); assertEquals(24200, p.price); assertEquals(.7, p.volume)
        val d = IDorba.parse("""<div class="catalog-block__item"><meta itemprop="name" content="Lambrusco Rose Di Bacco Rosato 0,75"><link itemprop="url" href="/catalog/a/"><meta itemprop="price" content="3800"></div>""", IDorba.home).offers.single()
        assertEquals("https://i-dorba.kz/catalog/a/", d.url); assertEquals(3800, d.price); assertEquals("sparkling", IDorba.section(d.title))
    }
}
