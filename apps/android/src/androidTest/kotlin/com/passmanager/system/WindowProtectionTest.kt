package com.passmanager.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.passmanager.app.MainActivity
import org.junit.Rule
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Time for the activity's first frame after it is resumed. */
private const val FirstFrameMs = 1_000L
private const val Shots = 3
private const val BetweenShotsMs = 300L

@RunWith(AndroidJUnit4::class)
class WindowProtectionTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun R_WINDOW_02_a_screenshot_shows_the_app_window_black() {
        val power = ApplicationProvider.getApplicationContext<Context>().getSystemService(PowerManager::class.java)
        assertTrue(power.isInteractive, "Precondition failed: the screen must be on and unlocked")

        // A plain white window of the test host, without FLAG_SECURE. If it comes out black the
        // screenshot shows nothing at all (screen off, capture refused), and a black result below
        // would prove nothing.
        rule.setContent { Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.White)) }
        rule.waitForIdle()
        assertFalse(screenshot().centreIsBlack(), "Precondition failed: a plain white window came out black")

        ActivityScenario.launch(MainActivity::class.java).use {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            SystemClock.sleep(FirstFrameMs)
            repeat(Shots) { shot ->
                assertTrue(
                    screenshot().centreIsBlack(),
                    "screenshot ${shot + 1} of $Shots shows the app's window: FLAG_SECURE is not in effect",
                )
                SystemClock.sleep(BetweenShotsMs)
            }
            assertTrue(power.isInteractive, "The screen went off during the test; the result proves nothing")
        }
    }

    private fun screenshot(): Bitmap {
        val shot = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()) {
            "the system returned no screenshot"
        }
        return if (shot.config == Bitmap.Config.HARDWARE) shot.copy(Bitmap.Config.ARGB_8888, false) else shot
    }

    /** The middle of the screen, away from the status and navigation bars, which the system draws. */
    private fun Bitmap.centreIsBlack(): Boolean {
        for (y in height / 5 until height * 4 / 5 step 16) {
            for (x in width / 10 until width * 9 / 10 step 16) {
                val pixel = getPixel(x, y)
                if (Color.red(pixel) > 8 || Color.green(pixel) > 8 || Color.blue(pixel) > 8) return false
            }
        }
        return true
    }
}
