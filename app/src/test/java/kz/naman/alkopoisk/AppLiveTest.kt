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
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun searchAndOpen() {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        rule.onNode(hasSetTextAction()).performTextInput("джемесон 0,7")
        rule.onNodeWithText("Найти лучшую цену").performClick()
        rule.waitUntil(90_000) { Thread.sleep(200); rule.onAllNodesWithText("Лучшая цена").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(4000); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File("build/shots").mkdirs(); File("build/shots/live.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.onNodeWithText("Лучшая цена").performClick()
        val i = shadowOf(rule.activity).nextStartedActivity
        println("OPEN ${i.action} ${i.data}"); Assert.assertTrue(i.data.toString().startsWith("https://"))
    }

    /** Старая сборка видит свежий релиз и целиком его скачивает. */
    @Test fun updateFromGithub() = kotlinx.coroutines.runBlocking {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        val r = Updater.check()!!
        val f = Updater.download(rule.activity, r) {}
        println("UPDATE ${BuildConfig.VERSION_NAME} -> ${r.version}, ${f.length()} байт")
        Assert.assertEquals(r.size, f.length())
        Updater.install(rule.activity, f)
        val i = shadowOf(rule.activity).nextStartedActivity
        println("INSTALL ${i.data} ${i.type}")
    }
}
