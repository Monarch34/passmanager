package com.passmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * How far above the navigation bar the system's clipboard box reaches, from Android 13 on:
 * measured on the emulator's Android 17 at 420 dpi, where it is 269 px of a 2.625 density.
 */
private const val SystemCopyBoxDp = 102.5f

/** What the app says after a copy, next to what the platform already says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CopyNoticeTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `R-CLIPBOARD-03 from Android 13 a plain copy is left to the system`() {
        assertNull(copyNotice("username", sensitive = false, clearAfterSeconds = 30, systemShowsCopies = true))
    }

    @Test
    fun `R-CLIPBOARD-03 on Android 12 a plain copy is confirmed by the app`() {
        assertEquals(
            "Username copied.",
            copyNotice("username", sensitive = false, clearAfterSeconds = 30, systemShowsCopies = false),
        )
    }

    @Test
    fun `R-CLIPBOARD-03 a secret copy says when the clipboard clears, on every version`() {
        for (system in listOf(true, false)) {
            assertEquals(
                "Password copied.\nThe clipboard clears in 30 seconds.",
                copyNotice("password", sensitive = true, clearAfterSeconds = 30, systemShowsCopies = system),
            )
        }
    }

    @Test
    fun `R-CLIPBOARD-03 on a phone that shows copies, the buttons say only what the system does not`() {
        lateinit var notices: Notices
        val copied = mutableListOf<String>()
        val target = CopyTarget(30) { value, _ -> copied += value }
        rule.setContent {
            notices = rememberNotices()
            PassManagerTheme {
                CompositionLocalProvider(LocalNotices provides notices) {
                    Row {
                        CopyAction("username", { "ada" }, sensitive = false, clipboard = target)
                        CopyAction("password", { "s3cret" }, sensitive = true, clipboard = target)
                    }
                }
            }
        }

        rule.onNodeWithContentDescription("Copy username").performClick()
        rule.waitForIdle()
        assertEquals(listOf("ada"), copied)
        assertNull(notices.shown.currentSnackbarData, "the app repeated the system's own word for a username")

        rule.onNodeWithContentDescription("Copy password").performClick()
        rule.waitUntil(5_000) { notices.shown.currentSnackbarData != null }
        assertEquals(
            "Password copied.\nThe clipboard clears in 30 seconds.",
            notices.shown.currentSnackbarData?.visuals?.message,
        )
    }

    @Test
    fun `R-CLIPBOARD-03 on a phone that shows copies, a notice stands above the system's own box`() {
        val said = "Password copied.\nThe clipboard clears in 30 seconds."
        val notices = SnackbarHostState()
        var ground = Color.Unspecified
        rule.setContent {
            PassManagerTheme(dark = true) {
                ground = noticeColours().container
                // The space the unlocked phase gives the host: the screen above the navigation bar.
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("screen")) {
                    NoticeHost(notices, Modifier.align(Alignment.BottomCenter))
                }
                LaunchedEffect(Unit) { notices.showSnackbar(said, duration = SnackbarDuration.Indefinite) }
            }
        }
        rule.onNodeWithText(said).assertExists()

        // The lowest row the notice's ground reaches, measured up from the bottom of the screen.
        val pixels = rule.onNodeWithTag("screen").captureToImage().toPixelMap()
        fun isGround(c: Color) = abs(c.red - ground.red) + abs(c.green - ground.green) + abs(c.blue - ground.blue) < 0.02f
        val lowest = (pixels.height - 1 downTo 0).first { y -> (0 until pixels.width).any { x -> isGround(pixels[x, y]) } }
        val clear = (pixels.height - 1 - lowest) / rule.density.density

        assertTrue(clear > SystemCopyBoxDp, "the notice comes down to $clear dp above the bar, under the system's box")
    }
}
