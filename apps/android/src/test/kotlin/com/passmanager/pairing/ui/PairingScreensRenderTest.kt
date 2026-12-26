package com.passmanager.pairing.ui

import androidx.compose.runtime.Composable
import com.passmanager.domain.item.ItemCategory
import com.passmanager.link.wire.EntryField
import com.passmanager.pairing.PairingModel
import com.passmanager.tools.ScreenRenderer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test

/**
 * Every screen of the desktop link, drawn from plain values: both themes, a small phone and a
 * large one. See [ScreenRenderer] for what that proves and what it deliberately does not.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class PairingScreensRenderTest {

    private val approval = PairingModel.Approval(
        req = 7,
        itemId = "id-1",
        title = "GitHub",
        subtitle = "ayse",
        desktop = "home-pc",
        sas = "27 49 13",
    )

    private val whole = PairingModel.Approval(
        req = 8,
        itemId = "id-2",
        title = "Personal Visa",
        subtitle = "",
        desktop = "home-pc",
        sas = "27 49 13",
        whole = PairingModel.Whole(
            ItemCategory.CARD,
            listOf(EntryField.CardNumber, EntryField.CardExpiry, EntryField.CardCode, EntryField.Cardholder, EntryField.UsedWith),
        ),
    )

    @Test
    fun `R-LINK-18 the question about a whole entry at both text sizes`() {
        for (scale in listOf(1f, 2f)) {
            ScreenRenderer.drawEverywhere("pair-approval-whole-$scale", fontScale = scale) {
                Active()
                ApprovalSheetContent(whole, armed = true, onDeny = {}, onSend = {})
            }
        }
        ScreenRenderer.drawEverywhere("pair-approval-2.0", fontScale = 2f) {
            Active()
            ApprovalSheetContent(approval, armed = true, onDeny = {}, onSend = {})
        }
    }

    @Test
    fun `the scan screen asks before it looks and says so when there is no camera`() {
        // The simulated phone has granted nothing, so this is the screen that asks.
        ScreenRenderer.drawEverywhere("pair-scan-asking") { ScanPane(hint = null, onText = { false }, onCancel = {}) }
        ScreenRenderer.drawEverywhere("pair-scan-no-camera", hasCamera = false) {
            ScanPane(hint = null, onText = { false }, onCancel = {})
        }
    }

    @Test
    fun `the way from a scanned code to a session`() {
        ScreenRenderer.drawEverywhere("pair-connecting") { ConnectingPane("home-pc", onCancel = {}) }
        ScreenRenderer.drawEverywhere("pair-code") { CodePane("482913", "home-pc", onCancel = {}) }
        ScreenRenderer.drawEverywhere("pair-sas-arming") {
            ConfirmSasPane("27 49 13", "home-pc", armed = false, onMatch = {}, onMismatch = {}, onCancel = {})
        }
        ScreenRenderer.drawEverywhere("pair-sas") {
            ConfirmSasPane("27 49 13", "home-pc", armed = true, onMatch = {}, onMismatch = {}, onCancel = {})
        }
    }

    @Test
    fun `a session and its ending`() {
        ScreenRenderer.drawEverywhere("pair-active") { Active(lastSent = "GitHub") }
        ScreenRenderer.drawEverywhere("pair-active-reconnecting") { Active(reconnecting = true, sendsWithoutAsking = true) }
        ScreenRenderer.drawEverywhere("pair-ended") {
            EndedPane("The computer ended the session.", onScanAgain = {}, onDone = {})
        }
        ScreenRenderer.drawEverywhere("pair-not-connected") {
            EndedPane("The code wasn't entered in time.", onScanAgain = {}, onDone = {}, connected = false)
        }
    }

    @Test
    fun `the approval sheet over the session before and after Send comes alive`() {
        ScreenRenderer.drawEverywhere("pair-approval-arming") {
            Active()
            ApprovalSheetContent(approval, armed = false, onDeny = {}, onSend = {})
        }
        ScreenRenderer.drawEverywhere("pair-approval") {
            Active()
            ApprovalSheetContent(approval, armed = true, onDeny = {}, onSend = {})
        }
    }

    @Composable
    private fun Active(reconnecting: Boolean = false, lastSent: String? = null, sendsWithoutAsking: Boolean = false) =
        ActivePane(
            desktop = "home-pc",
            sas = "27 49 13",
            reconnecting = reconnecting,
            sent = if (lastSent == null) 0 else 3,
            lastSent = lastSent,
            sendsWithoutAsking = sendsWithoutAsking,
            onSendWithoutAsking = {},
            onBack = {},
            onDisconnect = {},
        )
}
