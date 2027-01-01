package kz.naman.alkopoisk

import android.app.Application
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Остальным тестам вопрос о возрасте не мешает: «да» уже отвечено. */
class TestApp : Application() { override fun onCreate() { super.onCreate(); AgeGate.pass(this) } }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi", application = Application::class)
class AgeGateTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Test fun adultPassesOnce() {
        rule.onNodeWithText("Вам есть 21 год?").assertExists()
        assertFalse(AgeGate.passed(app))
        rule.onNodeWithText("Да, есть 21").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Вам есть 21 год?").assertDoesNotExist()
        assertTrue(AgeGate.passed(app))
    }

    @Test fun youngStaysOut() {
        rule.onNodeWithText("Нет").performClick()
        rule.onNodeWithText("Да, есть 21").assertDoesNotExist()
        rule.onNodeWithText("AlkoGo только для тех, кому уже есть 21 год.").assertExists()
        assertFalse(AgeGate.passed(app))
    }
}
