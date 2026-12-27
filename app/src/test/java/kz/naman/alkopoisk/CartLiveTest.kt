package kz.naman.alkopoisk

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

/** Набрать корзину из каталога и поиска на живых данных; только с -Dlive. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi")
class CartLiveTest {
    /** Ролик первого запуска закрывает главный экран */
    @get:Rule(order = -2) val noIntro = object : org.junit.rules.ExternalResource() {
        override fun before() { androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>().getSharedPreferences("intro_install", 0).edit().putBoolean("opened", true).commit() }
    }
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private fun shot(n: String) {
        Thread.sleep(2500); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File("build/shots").mkdirs(); File("build/shots/$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun await(t: String) = rule.waitUntil(120_000) { Thread.sleep(200); rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun back() { rule.activity.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }

    @Test fun fill() {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        await("Виски"); rule.onAllNodesWithText("Виски")[0].performClick(); await("Jameson")
        rule.onNodeWithText("Jameson").performClick(); await("Цены проверены сейчас")
        rule.onAllNodesWithContentDescription("В корзину")[1].performClick() // не самое дешёвое
        rule.onNodeWithContentDescription("Добавить ещё").performClick()
        await("Корзина · 2"); shot("cart1")
        back(); back()
        rule.onNode(hasSetTextAction()).performTextInput("beluga 0.5"); rule.onNode(hasSetTextAction()).performImeAction()
        await("Лучшая цена"); rule.onAllNodesWithContentDescription("В корзину")[0].performClick()
        await("Корзина · 3"); shot("cart2")
        rule.onNodeWithText("Корзина · 3").performClick()
        await("Доставка в сумму не входит"); shot("cart3")
        rule.onNodeWithText("Дешевле всего").performClick(); rule.waitForIdle()
        rule.onNodeWithText("выбрано", substring = true).assertExists(); shot("cart4")
val saved = androidx.lifecycle.ViewModelProvider(rule.activity)[CartViewModel::class.java].file
        Assert.assertEquals(3, Cart.load(saved.readText()).sumOf { it.qty })
        back(); rule.onNodeWithText("Лучшая цена").assertExists() // вернулись туда, откуда пришли
    }

    @Test fun syrup() {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        rule.onNode(hasSetTextAction()).performTextInput("сироп карамель"); rule.onNode(hasSetTextAction()).performImeAction()
        await("Лучшая цена"); shot("syrup")
        rule.onAllNodesWithText("Coffee Hub", substring = true).onFirst().assertExists()
    }
}
