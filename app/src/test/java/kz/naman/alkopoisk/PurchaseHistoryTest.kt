package kz.naman.alkopoisk

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kz.naman.alkopoisk.core.Offer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi")
class PurchaseHistoryTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app: Application get() = rule.activity.application
    private val log get() = PurchaseLog(File(app.noBackupFilesDir, "purchases"))
    private fun offer(s: String, url: String) = Offer(s, "Jameson", 10900, null, 0.7, url, null, null)

    @Test fun checkoutKeepsRejectedItemsAndPersistsOnlyConfirmedStore() {
        val vm = CartViewModel(app)
        val first = offer("XO", "a")
        for (o in listOf(first, first, offer("XO", "b"), offer("Magnum", "c"))) vm.add(o, listOf(o))
        vm.checkout("XO")
        vm.checkoutDone(false)
        assertTrue(log.read().isEmpty())
        vm.checkout("XO")
        vm.checkoutDone(true, setOf("b"))
        vm.checkoutDone(true)
        val purchase = log.read().single()
        assertEquals("XO", purchase.store)
        assertEquals(21800, purchase.total)
        assertEquals(2, purchase.items.single().qty)
        assertEquals(0.7, purchase.items.single().volume!!, 0.001)
        assertEquals(listOf("b","c"), CartViewModel(app).state.value.items.map { it.url })
        vm.clear()
        assertEquals(21800, log.read().single().total)
        vm.removePurchase(purchase)
        assertTrue(log.read().isEmpty())
    }

    @Test fun manualAndRepeatKeepOldPriceAndMergeQuantities() {
        val vm = CartViewModel(app)
        val x = offer("Magnum", "one")
        vm.add(x, listOf(x))
        vm.ordered("Magnum")
        vm.ordered("Magnum")
        val p = log.read().single()
        val newer = x.copy(price = 12500)
        val merged = repeatItems(Cart.add(emptyList(), newer, listOf(newer)), p).single()
        assertEquals(2, merged.qty)
        assertEquals(12500, merged.offer.price)
        assertEquals(10900, p.total)
    }

    @Test fun historyAccessibleWithEmptyCart() {
        var opened = false
        rule.setContent { AppTheme {
            CartScreen(CartState(), {}, { _, _ -> }, {}, {}, {}, {}, {}, onHistory = { opened = true })
        } }
        rule.onNodeWithText("История покупок").performClick()
        rule.runOnIdle { assertTrue(opened) }
    }
}
