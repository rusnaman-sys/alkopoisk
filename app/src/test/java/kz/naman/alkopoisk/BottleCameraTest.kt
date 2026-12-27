package kz.naman.alkopoisk

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi")
class BottleCameraTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun cameraOpensWithoutSourceChooserAndGalleryIsAvailableWithoutPermission() {
        rule.setContent { AppTheme { SearchScreen(UiState(), {}, {}, {}, {}, {}, {}) } }
        rule.onNodeWithContentDescription("Поиск по фото").performClick()
        rule.onNodeWithText("Выбрать из галереи").assertIsDisplayed().assertHasClickAction()
        rule.onNodeWithText("Разрешить доступ").assertIsDisplayed()
        rule.onNodeWithText("Выбрать фото").assertDoesNotExist()
        rule.onNodeWithText("Закрыть").performClick()
        rule.onNodeWithText("Выбрать из галереи").assertDoesNotExist()
    }
}
