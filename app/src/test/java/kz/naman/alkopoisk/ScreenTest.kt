package kz.naman.alkopoisk

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kz.naman.alkopoisk.core.Offer
import kz.naman.alkopoisk.core.Product
import kz.naman.alkopoisk.core.Products
import org.junit.Assert.assertEquals
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi", application = android.app.Application::class)
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private fun o(st: String, t: String, p: Int, old: Int?, v: Double, u: String) = Offer(st, t, p, old, v, u, null)
    private fun shot(n: String) {
        val f = File("build/shots/$n.png"); f.parentFile!!.mkdirs()
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun show(s: UiState, u: UpdateState = UpdateState(checked = true)) = rule.setContent { AppTheme { SearchScreen(s, {}, {}, {}, {}, {}, {}, u) } }

    @Test fun results() {
        show(UiState("jameson", "jameson", listOf(
            o("XO", "Виски Jameson 0,7 л.", 10690, 14445, .7, "a"), o("Elitalco", "Виски Jameson Irish Whiskey 40% (0,7L)", 11660, null, .7, "b"),
            o("Alcomag", "Jameson Original 0,7", 12410, null, .7, "c"), o("XO", "Виски Jameson Orange 0,7 л. + Coca-Cola, 0,25 л. 2 шт. В подарочной упаковке", 15485, null, .7, "d"),
            o("XO", "Виски Jameson 50 мл.", 1365, null, .05, "e"), o("Alcomag", "Jameson 1", 19000, null, 1.0, "f")),
            listOf(StoreStatus("XO", "", 3), StoreStatus("Elitalco", "", 1), StoreStatus("Alcomag", "", 2), StoreStatus("Lux Alco", "", -1), StoreStatus("Champagne", "", 0))))
        rule.onNodeWithText("Лучшая цена").assertExists(); rule.onNodeWithText("Виски Jameson 50 мл.").assertDoesNotExist()
        shot("results")
    }
    @Test fun photo() {
        val opened = ArrayList<String>()
        val x = o("XO", "Виски Jameson 0,7 л.", 10825, null, 0.7, "https://newxo.kz/product/jameson").copy(image = "https://cdn.insales-shop.ru/images/products/1/2/3/compact_a_b.jpg")
        rule.setContent { AppTheme { SearchScreen(UiState("j", "j", listOf(x)), {}, {}, {}, {}, {}, { opened += it }) } }
        shot("row")
        rule.onNodeWithText("Виски Jameson 0,7 л.").performClick()
        rule.onNodeWithText("Открыть на сайте XO").assertExists(); assertEquals(emptyList<String>(), opened) // нажатие на карточку на сайт не уводит
        rule.onNodeWithText("Открыть на сайте XO").performClick()
        rule.onNodeWithContentDescription("Закрыть фото").performClick(); rule.onNodeWithText("Открыть на сайте XO").assertDoesNotExist()
        rule.onNodeWithText("На сайт").performClick()
        assertEquals(listOf(x.url, x.url), opened)
    }
    @Test fun magnumCart() {
        fun item(t: String, p: Int, q: Int) = o("Magnum", t, p, null, 0.7, "https://kaspi.kz/shop/p/$p").let { CartItem(Product(Products.name(t), setOf(Products.key(t)), null, listOf(it)), 0.7, it.url, q) }
        val opened = ArrayList<String>()
        rule.setContent { AppTheme { androidx.compose.material3.Surface { CartScreen(CartState(listOf(item("Виски купажированный Jameson 40%, 0.7 л", 10229, 1), item("Ликер Aperol 11%, 0.7 л", 7990, 2))), {}, { _, _ -> }, {}, {}, {}, {}, { opened += it }) } } }
        shot("magnum-cart")
        rule.onNodeWithText("Kaspi: Jameson", substring = true).performClick()
        assertEquals(listOf("https://kaspi.kz/shop/p/10229"), opened)
    }
    @Test fun home() { show(UiState(input = "jame", history = listOf("Джек Дэниэлс 0.7", "beluga"))); shot("home") }
    @Test fun update() { show(UiState(history = listOf("beluga")), UpdateState(Release("1.0.7", 7, ""), checked = true)); shot("update") }
}
