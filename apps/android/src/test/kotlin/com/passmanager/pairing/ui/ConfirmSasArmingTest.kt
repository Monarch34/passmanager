package com.passmanager.pairing.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.passmanager.link.DesktopLink
import com.passmanager.pairing.PairingModel
import com.passmanager.pairing.SocketDesktop
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.theme.PassManagerTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.fail

/**
 * "They match" in its first moments on the screen, against the real desktop machine: what
 * counts is whether the desktop hears a yes, not only how the button looks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class ConfirmSasArmingTest {

    @get:Rule
    val rule = createComposeRule()

    private val desktop = SocketDesktop()
    private val model = PairingModel(
        vault = { emptyList() },
        dialer = { desktop.dialler() },
        scope = CoroutineScope(Dispatchers.Unconfined),
    )

    @AfterTest
    fun releaseEverything() {
        model.disconnect()
        desktop.close()
    }

    private inline fun <reified T : PairingModel.Screen> awaitScreen(): T {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (System.nanoTime() < deadline) {
            (model.screen as? T)?.let { return it }
            Thread.sleep(20)
        }
        fail("no ${T::class.simpleName}; the screen is ${model.screen::class.simpleName}")
    }

    /** The check numbers have just come up, and the test holds the clock. */
    private fun showTheNumbers() {
        model.open()
        model.scanned(desktop.qrText)
        val code = awaitScreen<PairingModel.Screen.ShowCode>().code
        desktop.await<DesktopLink.Output.EnterCode>()
        desktop.act { link, now -> link.enterCode(code, now) }
        awaitScreen<PairingModel.Screen.ConfirmSas>()
        rule.mainClock.autoAdvance = false
        rule.setContent { PassManagerTheme { PairingScreen(model, onClose = {}) } }
        rule.mainClock.advanceTimeByFrame()
    }

    private val theyMatch get() = rule.onNodeWithText("They match")

    @Test
    fun `R-LINK-11 a tap on They match does not count when the numbers have just appeared`() {
        showTheNumbers()
        rule.mainClock.advanceTimeBy(600)
        theyMatch.performClick()
        rule.mainClock.advanceTimeByFrame()
        theyMatch.assertIsNotEnabled()
        // The desktop, asked now, is still waiting for the phone's yes.
        Thread.sleep(300)
        assertIs<PairingModel.Screen.ConfirmSas>(model.screen)
        assertIs<DesktopLink.Phase.AwaitingConfirm>(desktop.link.phase)
    }

    @Test
    fun `R-LINK-11 a tap on They match counts when the numbers have been up for a moment`() {
        showTheNumbers()
        rule.mainClock.advanceTimeBy(800)
        theyMatch.performClick()
        awaitScreen<PairingModel.Screen.Active>()
    }

    @Test
    fun `R-LINK-11 They don't match counts at once when the numbers have just appeared`() {
        showTheNumbers()
        rule.onNodeWithText("They don't match").performClick()
        awaitScreen<PairingModel.Screen.Ended>()
    }

    @Test
    fun `R-LINK-11 a screen reader finds They match as a disabled button when it does not count yet`() {
        showTheNumbers()
        theyMatch.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertIsNotEnabled()
    }

    @Test
    fun `R-LINK-11 a screen reader can press They match when the numbers have been up for a moment`() {
        showTheNumbers()
        rule.mainClock.advanceTimeBy(800)
        theyMatch.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        awaitScreen<PairingModel.Screen.Active>()
    }
}
