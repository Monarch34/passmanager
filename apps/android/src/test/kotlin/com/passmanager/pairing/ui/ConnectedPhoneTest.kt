package com.passmanager.pairing.ui

import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.height
import com.passmanager.app.create
import com.passmanager.app.desktopSlot
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.items.VaultShell
import com.passmanager.link.DesktopLink
import com.passmanager.pairing.PairingModel
import com.passmanager.pairing.SocketDesktop
import com.passmanager.tools.ScreenRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val LinkTimeoutMs = 10_000L

/** What the phone does with its screen and its motor while a real desktop machine is connected to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConnectedPhoneTest {

    @get:Rule
    val rule = createComposeRule()

    private val github = VaultItem(
        ItemId.random(),
        createdAt = 1,
        updatedAt = 1,
        payload = ItemPayload.Login("GitHub", password = SecretText.of("hunter2")),
    )
    private val desktop = SocketDesktop()
    private val model = PairingModel(
        vault = { listOf(github) },
        dialer = { desktop.dialler() },
        scope = CoroutineScope(Dispatchers.Unconfined),
    )

    private lateinit var view: View
    private var vibrations = 0
    private val motor = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            vibrations++
        }
    }

    @AfterTest
    fun releaseEverything() {
        model.disconnect()
        desktop.close()
    }

    private fun waitFor(condition: () -> Boolean) = rule.waitUntil(LinkTimeoutMs) {
        rule.waitForIdle()
        condition()
    }

    private fun pair() {
        model.open()
        model.scanned(desktop.qrText)
        waitFor { model.screen is PairingModel.Screen.ShowCode }
        val code = (model.screen as PairingModel.Screen.ShowCode).code
        desktop.await<DesktopLink.Output.EnterCode>()
        desktop.act { link, now -> link.enterCode(code, now) }
        waitFor { model.screen is PairingModel.Screen.ConfirmSas }
        assertFalse(model.isConnected, "nothing is connected before the owner says the numbers match")
        model.confirmSas()
        waitFor { model.isConnected }
        desktop.await<DesktopLink.Output.Items>()
    }

    private fun connectedScreen() {
        rule.setContent {
            view = LocalView.current
            ConnectedPhone(model)
        }
        pair()
        waitFor { view.keepScreenOn }
    }

    @Test
    fun `R-LINK-13 the screen may sleep again when the computer is lost and stays on when it is back`() {
        connectedScreen()

        desktop.refusing = true
        desktop.cut()
        waitFor { !view.keepScreenOn }

        desktop.refusing = false
        waitFor { view.keepScreenOn }
    }

    @Test
    fun `R-LINK-13 the screen may sleep again when the computer ends the session`() {
        connectedScreen()
        desktop.act { link, now -> link.end(now) }
        waitFor { !view.keepScreenOn }
    }

    @Test
    fun `R-LINK-13 the screen may sleep again when the vault locks`() {
        connectedScreen()
        model.vaultLocked()
        waitFor { !view.keepScreenOn }
    }

    private fun ask() = desktop.act { link, now -> link.requestPassword(github.id.value, now) }

    @Test
    fun `R-LINK-14 a request is felt once although the phone is turned while it waits`() {
        val phone = StateRestorationTester(rule)
        phone.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides motor) { ConnectedPhone(model) }
        }
        pair()

        ask()
        waitFor { vibrations > 0 }
        phone.emulateSavedInstanceStateRestore()
        rule.waitForIdle()

        assertEquals(1, vibrations)
    }

    @Test
    fun `R-LINK-14 a request is not felt when it is answered without asking`() {
        rule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides motor) { ConnectedPhone(model) }
        }
        pair()
        model.sendWithoutAsking(true)

        ask()
        desktop.await<DesktopLink.Output.Password>()
        rule.waitForIdle()

        assertEquals(0, vibrations)
    }

    @Test
    fun `R-LINK-15 the phone does not say it is connected when it lost its computer`() {
        rule.setContent {
            ActivePane("home-pc", "27 49 13", reconnecting = true, 0, null, false, {}, {}, {})
        }
        rule.onNode(hasText("Connected to home-pc")).assertDoesNotExist()
        rule.onNode(hasText("Reconnecting to home-pc…")).assertExists()
        rule.onNode(hasText("The connection was lost. Nothing is sent until it is back.")).assertExists()
    }

    @Test
    fun `R-LINK-15 the list does not say the computer is connected when it is lost`() {
        val vault = AppHost(rule).model
        vault.create("correct horse battery staple")
        rule.setContent { VaultShell(vault.itemsModel, desktop = desktopSlot(model) {}) }
        pair()
        rule.onNode(hasContentDescription("Computer connected")).assertExists()

        desktop.refusing = true
        desktop.cut()
        waitFor { !model.isConnected }

        rule.onNode(hasContentDescription("Computer connected")).assertDoesNotExist()
        rule.onNode(hasContentDescription("Reconnecting to your computer")).assertExists()
    }

    private fun sessionAfterSending(title: String) = rule.setContent {
        ActivePane("home-pc", "27 49 13", reconnecting = false, 1, title, false, {}, {}, {})
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `R-LINK-16 Disconnect is whole on the screen when the session's facts do not fit`() {
        sessionAfterSending("GitHub")
        val button = rule.onNode(hasText("Disconnect")).getUnclippedBoundsInRoot()
        assertTrue(button.bottom <= rule.onRoot().getUnclippedBoundsInRoot().bottom, "it ends at ${button.bottom}")
    }

    @Test
    fun `R-LINK-16 the entry last sent keeps to one line when its name is long`() {
        sessionAfterSending("W".repeat(200))
        val label = rule.onNode(hasText("Last sent"), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val name = rule.onNode(hasText("WWW", substring = true), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(label.height, name.height)
    }
}
