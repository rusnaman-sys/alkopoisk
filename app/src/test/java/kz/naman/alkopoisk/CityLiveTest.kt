package kz.naman.alkopoisk

import android.graphics.Bitmap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import kz.naman.alkopoisk.core.City
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Переезд между городами на живых данных; только с -Dlive. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi")
class CityLiveTest {
    @get:Rule(order = -2) val clean = object : org.junit.rules.ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            app.getSharedPreferences("intro_install", 0).edit().putBoolean("opened", true).commit()
            CityPref.save(app, City.Almaty)
            City.entries.forEach { File(app.filesDir, it.key("cart") + ".json").delete(); app.getSharedPreferences(it.key("favorite_drinks"), 0).edit().clear().commit() }
        }
        override fun after() { City.now = City.Almaty }
    }
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private fun shot(n: String) {
        Thread.sleep(2500); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File("build/shots").mkdirs(); File("build/shots/$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun await(t: String, part: Boolean = false) = rule.waitUntil(90_000) { Thread.sleep(200); ShadowLooper.idleMainLooper(); rule.onAllNodesWithText(t, part).fetchSemanticsNodes().isNotEmpty() }
    private fun back() { rule.activity.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun move(from: String, to: String) {
        rule.onNodeWithText(" $from").performClick(); await("Город")
        rule.onNodeWithText(to).performClick()
        rule.waitUntil(30_000) { Thread.sleep(200); ShadowLooper.idleMainLooper(); City.now.title == to && rule.onAllNodesWithText(" $to").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun thereAndBack() {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        await("Только проверенные скидки"); shot("live_almaty")
        move("Алматы", "Астана")
        await("Только проверенные скидки"); shot("live_astana")
        rule.onNodeWithText("Только проверенные скидки").performClick()
        await("Дешевле, чем ещё в", true); shot("live_deals")
        rule.onAllNodesWithText("Дешевле, чем ещё в", true)[0].performClick()
        await("Цены проверены сейчас"); shot("live_deal")
        rule.onAllNodesWithContentDescription("В корзину")[0].performClick()
        rule.onAllNodesWithContentDescription("избранное", true, true)[0].performClick()
        back(); back(); await("Каталог")
        await("Список · 1"); shot("live_added")
        move("Астана", "Алматы"); await("Каталог")
        rule.onNodeWithText("Список").assertExists(); rule.onNodeWithText("Список · 1").assertDoesNotExist()
        move("Алматы", "Астана"); await("Список · 1")
        rule.onNodeWithText("Избранное").performClick(); await("Мои товары"); shot("live_favorites")
        rule.onNodeWithText("Список · 1").performClick(); await("Итого, 1 шт."); shot("live_cart")
        rule.onNodeWithText("Оформить в", true).assertExists()
    }

    /** Каждый новый город открывается: каталог на месте, поиск спрашивает его магазины. */
    @Test fun newCities() {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        var from = "Алматы"
        for ((city, drink) in listOf(City.Karaganda to "джемесон", City.Oskemen to "джемесон", City.Atyrau to "вино", City.Shymkent to "вино")) {
            await("Каталог"); move(from, city.title); from = city.title
            rule.waitUntil(60_000) { Thread.sleep(200); ShadowLooper.idleMainLooper(); rule.onAllNodesWithText("Обновлён", true).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasSetTextAction()).performTextInput(drink); rule.onNodeWithContentDescription("Найти лучшую цену").performClick()
            rule.waitUntil(90_000) { Thread.sleep(200); ShadowLooper.idleMainLooper(); rule.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).fetchSemanticsNodes().isEmpty() }
            shot("live_${city.id}"); back()
        }
    }
}
