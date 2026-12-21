package fr.roadly.feature.settings


import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import fr.roadly.core.navigation.CarRequest
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import fr.roadly.core.designsystem.theme.RoadlyTheme
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Rendu PNG des réglages Android Auto. Inactif sans -PscreenshotsDir. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w372dp-h832dp-xhdpi")
class SteeringWheelScreenshots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dir = System.getProperty("roadly.screenshots.dir")

    @Before fun enabled() = assumeTrue(dir != null)

    private fun shot(name: String, content: @Composable () -> Unit) {
        rule.setContent { RoadlyTheme(darkTheme = true, drivingMode = false) { Box(Modifier.fillMaxSize().background(Color(0xFF121417))) { content() } } }
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnIdle { view.draw(android.graphics.Canvas(bmp)) }
        File(dir!!).mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun searchGoesStraightToTheRightPage() {
        val context = rule.activity
        for ((key, page) in listOf("gÉMini" to SettingsPage.ANDROID_AUTO, "amoled" to SettingsPage.DISPLAY,
            "carte hors ligne" to SettingsPage.DATA, "nightly" to SettingsPage.UPDATES, "péage" to SettingsPage.ROUTES)) {
            assertTrue(SettingsEntry.Page(page) in findSettings(context, key))
        }
    }

    @Test @Config(qualifiers = "w360dp-h760dp-xhdpi", fontScale = 1.3f)
    fun received() {
        var reset = false
        shot("gemini_received") {
            Column(Modifier.padding(16.dp).padding(top = 30.dp)) {
                SteeringWheelDiagnostic(CarRequest.STARTED) { reset = true }
            }
        }
        rule.onNodeWithText("Effacer le résultat").performClick()
        rule.runOnIdle { assertTrue(reset) }
    }
}
