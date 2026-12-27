package kz.naman.alkopoisk

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import java.io.File

/** Всё приложение целиком на живых магазинах; только с -Dlive. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi")
class AppLiveTest {
    /** Ролик первого запуска закрывает главный экран */
    @get:Rule(order = -2) val noIntro = object : org.junit.rules.ExternalResource() {
        override fun before() { androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>().getSharedPreferences("intro_install", 0).edit().putBoolean("opened", true).commit() }
    }
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun searchAndOpen() {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        rule.onNode(hasSetTextAction()).performTextInput("джемесон 0,7")
        rule.onNodeWithContentDescription("Найти лучшую цену").performClick()
        try { rule.waitUntil(60_000) { Thread.sleep(200); rule.onAllNodesWithText("Лучшая цена").fetchSemanticsNodes().isNotEmpty() } }
        catch (e: Throwable) { println("ЭКРАН: " + rule.onRoot().fetchSemanticsNode().let { n -> texts(n) }); throw e }
        Thread.sleep(4000); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File("build/shots").mkdirs(); File("build/shots/live.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.onNodeWithText("Лучшая цена").performClick()
        rule.waitUntil(30_000) { Thread.sleep(200); org.robolectric.shadows.ShadowLooper.idleMainLooper(); rule.onAllNodes(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).fetchSemanticsNodes().isEmpty() && rule.onAllNodesWithText("Описание с сайта", substring = true).fetchSemanticsNodes().isNotEmpty() } // описание и большое фото загрузилось
        org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.let { v ->
            val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
            java.io.File("build/shots/photo.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.onNodeWithContentDescription("Закрыть фото").performClick()
        rule.onAllNodesWithText("На сайт")[0].performClick()
        val i = shadowOf(rule.activity).nextStartedActivity
        println("OPEN ${i.action} ${i.data}"); Assert.assertTrue(i.data.toString().startsWith("https://"))
    }

    private fun texts(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
        n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }.orEmpty().map { it.text } + n.children.flatMap(::texts)

    /** Старая сборка видит свежий релиз, и ссылка на файл живая. */
    @Test fun updateFromGithub() = kotlinx.coroutines.runBlocking {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        val r = Updater.check()!!
        Assert.assertTrue(r.url.startsWith("https://github.com/rusnaman-sys/alkopoisk/") && r.url.endsWith(".apk"))
        Assert.assertTrue(kz.naman.alkopoisk.core.Http.get(r.url).startsWith("PK"))
    }
}
