package kz.naman.alkopoisk

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kz.naman.alkopoisk.core.Offer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun offer(n: String, store: String = "XO") = Offer(store, "Виски $n 0,7 л", 10900, null, .7, "https://x.kz/$n", null)
    private fun wipe() {
        File(app.filesDir, "cart.json").delete(); File(app.noBackupFilesDir, "purchases").deleteRecursively()
        app.getSharedPreferences("favorite_drinks", 0).edit().clear().commit()
    }

    /** Удалили приложение, поставили заново, восстановили: всё на месте, а повторное восстановление ничего не удваивает. */
    @Test fun survivesReinstall() = runBlocking {
        wipe()
        val cart = CartViewModel(app); val drinks = DrinksViewModel(app)
        cart.add(offer("Magnum", "Magnum"), emptyList()); cart.ordered("Magnum")
        cart.add(offer("Jameson"), emptyList()); cart.change("https://x.kz/Jameson", 2)
        drinks.toggle(offer("Tullamore"), emptyList(), null)
        val text = cart.backup(drinks.state.value.rows).write()
        val before = cart.backup(emptyList())
        wipe()
        val c = CartViewModel(app); val d = DrinksViewModel(app)
        c.add(offer("Bushmills"), emptyList())
        val b = Backup.read(text)!!
        assertEquals(1 to 1, c.restore(b)); assertEquals(1, d.restore(b.drinks))
        assertEquals(0 to 0, c.restore(b)); assertEquals(0, d.restore(b.drinks))
        val after = CartViewModel(app).backup(DrinksViewModel(app).state.value.rows)
        assertEquals(mapOf("https://x.kz/Bushmills" to 1, "https://x.kz/Jameson" to 3), after.cart.associate { it.url to it.qty })
        assertEquals(before.purchases, after.purchases)
        assertEquals("https://x.kz/Tullamore", after.drinks.single().item.url)
        wipe()
    }

    @Test fun rejectsForeignAndUnsafe() {
        for (s in listOf("", "{}", "[]", "не json", """{"app":"Other","version":1}""")) assertNull(Backup.read(s))
        val good = Cart.add(emptyList(), offer("Jameson"), emptyList())
        val bad = Cart.add(emptyList(), offer("Evil").copy(url = "intent://evil"), emptyList())
        val id = "1-00000000-0000-0000-0000-000000000000"
        val b = Backup.read(Backup(good + bad, emptyList(), listOf(Purchase("../../cart", 1, good), Purchase(id, 1, good))).write())!!
        assertEquals(listOf("https://x.kz/Jameson"), b.cart.map { it.url })
        assertEquals(listOf(id), b.purchases.map { it.id })
    }
}
