package kz.naman.alkopoisk

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

/** Каталог от раздела до цен на живых данных; только с -Dlive. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi")
class CatalogLiveTest {
    /** Ролик первого запуска закрывает главный экран */
    @get:Rule(order = -2) val noIntro = object : org.junit.rules.ExternalResource() {
        override fun before() { androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>().getSharedPreferences("intro_install", 0).edit().putBoolean("opened", true).commit() }
    }
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private fun shot(n: String) {
        Thread.sleep(3000); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File("build/shots").mkdirs(); File("build/shots/$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun await(t: String) = rule.waitUntil(90_000) { Thread.sleep(200); rule.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty() }

    @Test fun whisky() {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        await("Виски"); shot("cat1")
        rule.onAllNodesWithText("Виски")[0].performClick()
        await("Jameson"); shot("cat2")
        rule.onNode(hasSetTextAction()).performTextInput("джемесон"); shot("cat2f")
        rule.onNode(androidx.compose.ui.test.hasText("Jameson")).assertExists()
        rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("фото") { it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsActions.OnClick) { null }?.label == "Увеличить фото" })[0].performClick()
        rule.waitUntil(60_000) { Thread.sleep(200); org.robolectric.shadows.ShadowLooper.idleMainLooper(); rule.onAllNodesWithText("Описание с сайта", substring = true).fetchSemanticsNodes().isNotEmpty() && rule.onAllNodes(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).fetchSemanticsNodes().isEmpty() }
        org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.let { v ->
            val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
            java.io.File("build/shots/catphoto.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.onNodeWithText("Цены и магазины").performClick()
        await("Цены проверены сейчас"); shot("cat3")
        rule.onNodeWithText("Лучшая цена").assertExists()
        rule.activity.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle(); rule.onNodeWithText("Найти в разделе").assertDoesNotExist() // фильтр сохранился
        rule.onNodeWithText("Jameson Orange").assertExists()
        rule.activity.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        await("Каталог")
    }

    /** На телефоне лежит старый каталог без сиропов, но при запуске раздел всё равно появляется. */
    @Test fun staleCatalogRefreshes() = kotlinx.coroutines.runBlocking {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        val dir = File("build/tmp/stale").apply { deleteRecursively(); mkdirs() }
        File(dir, "index.json").writeText("""{"at":"2026-12-26T02:47:14Z","sections":[{"id":"whisky","t":"Виски","n":1}]}""")
        File(dir, "syrup.json").writeText("[]"); File(dir, "syrup.at").writeText("старый")
        val r = CatalogRepo(dir)
        Assert.assertEquals(1, r.savedIndex()!!.categories.size)
        val i = r.freshIndex(); Assert.assertTrue(i.categories.any { it.id == "syrup" })
        Assert.assertTrue(r.products("syrup", i.at).size > 100)
        Assert.assertEquals(i, r.savedIndex())
    }

    @Test fun syrupTile() {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        await("Виски"); rule.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText("Сиропы")); shot("tile")
        rule.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText("Сиропы")) // плашка обновления могла сдвинуть список
        rule.onAllNodesWithText("Сиропы").onLast().performClick(); await("Карамель"); shot("syrups")
    }
}
