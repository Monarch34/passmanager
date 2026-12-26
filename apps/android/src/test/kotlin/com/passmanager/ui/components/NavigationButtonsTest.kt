package com.passmanager.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.takeInsets
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertTrue

/** A page longer than the screen, under what the phone is moved with. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationButtonsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** How light the page is [up] from the bottom of the screen; the page itself is white, in the dark theme. */
    private fun lightAt(up: Dp): Float {
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        return pixels[pixels.width / 2, pixels.height - with(rule.density) { up.roundToPx() }].luminance()
    }

    @Test
    fun `R-ACCESS-09 a page is dimmed under the navigation buttons and nowhere else`() {
        rule.setContent {
            PassManagerTheme(dark = true) {
                ScreenScaffold("Page", onBack = null) { Box(Modifier.fillMaxWidth().height(2000.dp).background(Color.White)) }
            }
        }

        rule.takeInsets { px ->
            setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(48.dp)))
            setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, 0, 0, px(48.dp)))
        }
        assertTrue(lightAt(24.dp) < 0.05f, "the page is ${lightAt(24.dp)} light under the buttons")
        assertTrue(lightAt(56.dp) > 0.95f, "the page is dimmed above the buttons too")

        // Gestures: a line to read the page around, and nothing to press.
        rule.takeInsets { px -> setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(24.dp))) }
        assertTrue(lightAt(12.dp) > 0.95f, "the page is dimmed where there are no buttons")
    }
}
