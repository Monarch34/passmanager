package com.passmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val Said = "Password copied.\nThe clipboard clears in 30 seconds."

/** The short line a screen says at the bottom, as it is drawn in the dark theme. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoticeTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `R-FLOW-39 a notice goes when a question is asked over the screen`() {
        lateinit var notices: Notices
        var asking by mutableStateOf(false)
        rule.setContent {
            notices = rememberNotices()
            PassManagerTheme {
                CompositionLocalProvider(LocalNotices provides notices) {
                    if (asking) ConfirmSheet("Delete this entry?", "It can't be undone.", "Delete", {}, {})
                }
            }
        }
        rule.runOnIdle { notices.say(Said) }
        rule.waitUntil(5_000) { notices.shown.currentSnackbarData != null }

        asking = true
        rule.waitForIdle()

        assertNull(notices.shown.currentSnackbarData)
    }

    @Test
    fun `R-ACCESS-05 a notice in the dark theme is drawn dark and its words read at 4·5 to 1`() {
        val notices = SnackbarHostState()
        var ink = Color.Unspecified
        rule.setContent {
            PassManagerTheme(dark = true) {
                ink = noticeColours().content
                Box(Modifier.size(360.dp, 160.dp).background(MaterialTheme.colorScheme.background)) {
                    NoticeHost(notices, Modifier.align(Alignment.BottomCenter).testTag("notices"))
                }
                LaunchedEffect(Unit) { notices.showSnackbar(Said, duration = SnackbarDuration.Indefinite) }
            }
        }
        rule.onNodeWithText(Said).assertExists()

        // What covers most of the notice is the notice's own ground.
        val pixels = rule.onNodeWithTag("notices").captureToImage().toPixelMap()
        val counts = HashMap<Color, Int>()
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val c = pixels[x, y]
            counts[c] = (counts[c] ?: 0) + 1
        }
        val ground = counts.maxBy { it.value }.key

        assertTrue(ground.luminance() < 0.1f, "the notice's ground is light in the dark theme: $ground")
        val contrast = (ink.luminance() + 0.05f) / (ground.luminance() + 0.05f)
        assertTrue(contrast >= 4.5f, "the notice's words read at $contrast:1 on its ground")
    }
}
