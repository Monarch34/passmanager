package com.passmanager.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.passmanager.app.AppModel
import com.passmanager.app.attachBytes
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.query
import com.passmanager.app.save
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.format.VaultDescriptor
import com.passmanager.domain.item.ItemCategory
import com.passmanager.link.wire.EntryField
import com.passmanager.pairing.PairingModel
import com.passmanager.pairing.ui.ActivePane
import com.passmanager.pairing.ui.ApprovalSheetContent
import com.passmanager.pairing.ui.CodePane
import com.passmanager.pairing.ui.ConfirmSasPane
import com.passmanager.pairing.ui.ConnectingPane
import com.passmanager.pairing.ui.EndedPane
import com.passmanager.pairing.ui.ScanPane
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.screens.AboutScreen
import com.passmanager.items.AddEditItemScreen
import com.passmanager.unlock.CreateVaultScreen
import com.passmanager.pairing.ui.DesktopBanner
import com.passmanager.ui.screens.GeneratorScreen
import com.passmanager.items.ItemDetailScreen
import com.passmanager.unlock.LockScreen
import com.passmanager.settings.AutofillSection
import com.passmanager.settings.AutofillState
import com.passmanager.settings.SettingsScreen
import com.passmanager.items.VaultShell
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Verifies R-ACCESS-01: every tappable control, toggle and text field on the phone exposes
 * a screen-reader name and role in the merged semantics tree.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class AccessibilityTest {

    @Test
    fun `R-ACCESS-01 create vault screen has a name and a role on every control`() {
        val empty = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)
        assertAccessible("CreateVaultScreen") { CreateVaultScreen(empty.unlockModel) }
    }

    @Test
    fun `R-ACCESS-01 lock screen has a name and a role on every control`() {
        val model = openVault()
        model.lock()
        assertAccessible("LockScreen") { LockScreen(model.unlockModel) }
        assertAccessible("LockScreen (over a page)") { LockScreen(model.unlockModel, onClose = {}) }
    }

    @Test
    fun `R-ACCESS-01 vault list screen has a name and a role on every control`() {
        val model = openVault()
        assertAccessible("VaultShell") {
            Column(Modifier.fillMaxSize()) {
                DesktopBanner(sending = false, reconnecting = false, sent = 2, onOpen = {})
                VaultShell(model.itemsModel)
            }
        }
        model.query = "GitHub"
        assertAccessible("VaultShell (searching)") { VaultShell(model.itemsModel) }
    }

    @Test
    fun `R-ACCESS-01 item detail login screen has a name and a role on every control`() {
        val model = openVault()
        val login = model.items.first { it.payload.title == "GitHub" }
        assertAccessible("ItemDetailScreen (login)") {
            ItemDetailScreen(model.itemsModel, login, onEdit = {}, onOpen = {}, onBack = {})
        }
    }

    @Test
    fun `R-ACCESS-01 item detail card screen has a name and a role on every control`() {
        val model = openVault()
        val card = model.items.first { it.payload.title == "Personal Visa" }
        assertAccessible("ItemDetailScreen (card)") {
            ItemDetailScreen(model.itemsModel, card, onEdit = {}, onOpen = {}, onBack = {})
        }
    }

    @Test
    fun `R-ACCESS-01 add and edit item screen has a name and a role on every control`() {
        val model = openVault()
        val login = model.items.first { it.payload.title == "GitHub" }
        val card = model.items.first { it.payload.title == "Personal Visa" }
        assertAccessible("AddEditItemScreen (new)") {
            AddEditItemScreen(model.itemsModel, existing = null, onDone = {})
        }
        assertAccessible("AddEditItemScreen (login)") {
            AddEditItemScreen(model.itemsModel, existing = login, onDone = {})
        }
        assertAccessible("AddEditItemScreen (card)") {
            AddEditItemScreen(model.itemsModel, existing = card, onDone = {})
        }
    }

    @Test
    fun `R-ACCESS-01 settings screen has a name and a role on every control`() {
        val model = openVault()
        assertAccessible("SettingsScreen") { SettingsScreen(model.settingsModel, onBack = {}) }
        assertAccessible("SettingsScreen (autofill)") {
            AutofillSection(AutofillState(on = true, hasChrome = true, inChrome = true), onAndroid = {}, onChrome = {})
        }
    }

    @Test
    fun `R-ACCESS-01 generator screen has a name and a role on every control`() {
        assertAccessible("GeneratorScreen") { GeneratorScreen(onBack = {}, clearAfterSeconds = 30) }
    }

    @Test
    fun `R-ACCESS-01 about screen has a name and a role on every control`() {
        assertAccessible("AboutScreen") { AboutScreen(onBack = {}) }
    }

    @Test
    fun `R-ACCESS-01 pairing screens have a name and a role on every control`() {
        val approval = PairingModel.Approval(
            req = 7,
            itemId = "id-1",
            title = "GitHub",
            subtitle = "ayse",
            desktop = "home-pc",
            sas = "27 49 13",
        )
        assertAccessible("ScanPane (asking)") { ScanPane(hint = null, onText = { false }, onCancel = {}) }
        assertAccessible("ConnectingPane") { ConnectingPane("home-pc", onCancel = {}) }
        assertAccessible("CodePane") { CodePane("482913", "home-pc", onCancel = {}) }
        assertAccessible("ConfirmSasPane") {
            ConfirmSasPane("27 49 13", "home-pc", armed = true, onMatch = {}, onMismatch = {}, onCancel = {})
        }
        assertAccessible("ActivePane") {
            ActivePane(
                desktop = "home-pc",
                sas = "27 49 13",
                reconnecting = false,
                sent = 3,
                lastSent = "GitHub",
                sendsWithoutAsking = false,
                onSendWithoutAsking = {},
                onBack = {},
                onDisconnect = {},
            )
        }
        assertAccessible("EndedPane") {
            EndedPane("The computer ended the session.", onScanAgain = {}, onDone = {})
        }
        assertAccessible("ApprovalSheetContent") {
            ApprovalSheetContent(approval, armed = true, onDeny = {}, onSend = {})
        }
        val whole = PairingModel.Approval(
            req = 8,
            itemId = "id-2",
            title = "Wi-Fi",
            subtitle = "",
            desktop = "home-pc",
            sas = "27 49 13",
            whole = PairingModel.Whole(ItemCategory.NOTE, listOf(EntryField.Notes)),
        )
        assertAccessible("ApprovalSheetContent (whole entry)") {
            ApprovalSheetContent(whole, armed = true, onDeny = {}, onSend = {})
        }
    }

    private fun item(payload: ItemPayload) =
        VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload = payload)

    private fun openVault(): AppModel {
        // The tree under test does not depend on the key's cost; the file format's floor is enough.
        val model = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined, createCost = FloorCost)
        model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        val login = item(
            ItemPayload.Login(
                "GitHub",
                username = "ayse",
                address = "https://github.com",
                password = SecretText.of("hunter2"),
            )
        )
        model.save(login)
        model.attachBytes(login, "recovery.txt", "text/plain", "1234-5678".encodeToByteArray())
        model.save(
            item(
                ItemPayload.Card(
                    "Personal Visa",
                    cardholderName = "AYSE YILMAZ",
                    cardNumber = SecretText.of("4111111111111111"),
                    cardCvc = SecretText.of("318"),
                    cardExpiry = "0428",
                    colour = 1,
                    linkedApps = listOf("Netflix", "Spotify"),
                )
            )
        )
        return model
    }

    private fun assertAccessible(screen: String, content: @Composable () -> Unit) =
        SemanticsAudit.assertAccessible(screen, content = content)

    private companion object {
        val FloorCost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
    }
}
