package kz.naman.alkopoisk

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kz.naman.alkopoisk.core.Offer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CartStoreTest {
    /** Корзина переживает закрытие приложения. */
    @Test fun survivesRestart() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val o = Offer("XO", "Виски Jameson 0,7 л", 100, null, .7, "u", null)
        CartViewModel(app).apply { add(o, listOf(o)); change("u", 1) }
        val c = CartViewModel(app)
        assertEquals(2, c.state.value.count)
        c.clear()
        assertEquals(0, CartViewModel(app).state.value.count)
    }

    /** Заказ оформлен, но один напиток магазин не принял: он остаётся в списке. */
    @Test fun keepsWhatStoreRefused() {
        val c = CartViewModel(ApplicationProvider.getApplicationContext())
        for (u in listOf("a", "b")) c.add(Offer("XO", "Виски $u 0,7 л", 100, null, .7, u, null), emptyList())
        c.add(Offer("Elitalco", "Водка c 0,5 л", 100, null, .5, "c", null), emptyList())
        c.checkout("XO"); c.checkoutDone(true, setOf("b"))
        assertEquals(listOf("b", "c"), c.state.value.items.map { it.url })
        c.clear()
    }
}
