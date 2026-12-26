package com.passmanager.ui.screens

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.query
import com.passmanager.app.save
import com.passmanager.app.unlock
import com.passmanager.ui.components.ConfirmSheet
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.items.AddEditItemScreen
import com.passmanager.items.ItemDetailScreen
import com.passmanager.items.DesktopSlot
import com.passmanager.items.VaultShell
import androidx.compose.material3.DrawerValue
import com.passmanager.pairing.ui.DesktopBanner
import com.passmanager.settings.AutofillSection
import com.passmanager.settings.AutofillState
import com.passmanager.settings.SettingsScreen
import com.passmanager.ui.components.GeneratorSheet
import com.passmanager.unlock.CreateVaultScreen
import com.passmanager.unlock.LockScreen
import com.passmanager.tools.AutofillChoice
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.SignedPackages
import com.passmanager.app.AppModel
import com.passmanager.ui.components.GeneratorControls
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class VaultScreensRenderTest {

    /** The header, the search pill and the chip row, each an item of the lazy list. */
    private val HeaderItems = 3

    private fun item(payload: ItemPayload) = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload = payload)

    private fun openVault(): AppModel {
        // With an immediate dispatcher, so the key is derived before the next line.
        val model = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)
        model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        model.save(item(ItemPayload.Login("GitHub", username = "ayse", address = "https://github.com", password = SecretText.of("hunter2"))))
        val visa = item(ItemPayload.Card(
            "Personal Visa",
            cardholderName = "AYSE YILMAZ",
            cardNumber = SecretText.of("4111111111111111"),
            cardCvc = SecretText.of("318"),
            cardExpiry = "0428",
            colour = 1,
            linkedApps = listOf("Netflix", "Spotify", "Booking.com"),
        ))
        val amex = item(ItemPayload.Card(
            "Travel card",
            cardholderName = "AYSE YILMAZ",
            cardNumber = SecretText.of("374245455400126"),
            cardExpiry = "1127",
            colour = 2,
        ))
        model.save(visa)
        model.save(amex)
        model.save(item(ItemPayload.Bank(
            "Demo Bank",
            bankName = "Demo",
            password = SecretText.of("1234-abcd"),
            cardIds = listOf(visa.id, amex.id),
        )))
        model.save(item(ItemPayload.Note("Wi-Fi", notes = SecretText.of("the router password"))))
        return model
    }

    @Test
    fun `the list with the way in to the desktop link`() {
        val model = openVault()
        ScreenRenderer.drawEverywhere("vault-list") { VaultShell(model.itemsModel) }
    }

    @Test
    fun `a vault with nothing in it, and a search that finds nothing`() {
        val empty = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)
        empty.create("correct horse battery staple")
        ScreenRenderer.drawEverywhere("vault-empty") { VaultShell(empty.itemsModel) }

        val model = openVault()
        model.query = "nothing here is called this"
        ScreenRenderer.drawEverywhere("vault-nomatch") { VaultShell(model.itemsModel) }
    }

    /** Only here can the last row collide with the floating buttons. */
    @Test
    fun `a list long enough to scroll under the buttons`() {
        val model = openVault()
        repeat(30) { n ->
            model.save(item(ItemPayload.Login("Account $n", username = "ayse", password = SecretText.of("hunter2"))))
        }
        ScreenRenderer.drawEverywhere("vault-scrolled-end") {
            // Not scrolled by an effect, which would race the list's first layout.
            val list = remember { LazyListState(firstVisibleItemIndex = model.items.size) }
            VaultShell(model.itemsModel, list)
        }
    }

    @Test
    fun `a card, and a bank with cards on it`() {
        val model = openVault()
        val card = model.items.first { it.payload.title == "Personal Visa" }
        val bank = model.items.first { it.payload.title == "Demo Bank" }
        ScreenRenderer.drawEverywhere("vault-detail-card") {
            ItemDetailScreen(model.itemsModel, card, onEdit = {}, onOpen = {}, onBack = {})
        }
        // The number has to wrap between groups, and the face to grow with it.
        ScreenRenderer.drawEverywhere("vault-detail-card-huge", fontScale = 2f) {
            ItemDetailScreen(model.itemsModel, card, onEdit = {}, onOpen = {}, onBack = {})
        }
        ScreenRenderer.drawEverywhere("vault-detail-bank") {
            ItemDetailScreen(model.itemsModel, bank, onEdit = {}, onOpen = {}, onBack = {})
        }
        ScreenRenderer.drawEverywhere("vault-editor-card") {
            AddEditItemScreen(model.itemsModel, existing = card, onDone = {})
        }
    }

    @Test
    fun `the editor, and what it asks in its own window`() {
        val model = openVault()
        ScreenRenderer.drawEverywhere("vault-editor") {
            AddEditItemScreen(model.itemsModel, existing = null, onDone = {})
        }
        // A field's label is a placeholder while it is empty, and its name once it is not.
        ScreenRenderer.drawEverywhere("vault-editor-filled") {
            AddEditItemScreen(
                model.itemsModel,
                existing = model.items.first { it.payload.title == "GitHub" },
                onDone = {},
            )
        }
        ScreenRenderer.drawEverywhere("sheet-generate") {
            Box(Modifier.fillMaxSize()) {
                AddEditItemScreen(model.itemsModel, existing = null, onDone = {})
                GeneratorSheet(onUse = {}, onCancel = {})
            }
        }
        val login = model.items.first { it.payload.title == "GitHub" }
        ScreenRenderer.drawEverywhere("sheet-delete-entry") {
            Box(Modifier.fillMaxSize()) {
                ItemDetailScreen(model.itemsModel, login, onEdit = {}, onOpen = {}, onBack = {})
                ConfirmSheet(
                    title = "Delete \u201cGitHub\u201d?",
                    body = "The entry and its attachments are deleted from this vault. This can't be undone.",
                    confirm = "Delete",
                    destructive = true,
                    onConfirm = {},
                    onCancel = {},
                )
            }
        }
    }

    @Test
    fun `the desktop banner in every state it has`() {
        val model = openVault()
        for ((name, state) in listOf(
            "vault-list-live" to Triple(false, false, 0),
            "vault-list-autosend" to Triple(true, false, 3),
            "vault-list-reconnecting" to Triple(false, true, 3),
        )) {
            val (sending, reconnecting, sent) = state
            ScreenRenderer.drawEverywhere(name) {
                VaultShell(
                    model.itemsModel,
                    desktop = DesktopSlot(live = true, connected = !reconnecting) {
                        DesktopBanner(sending = sending, reconnecting = reconnecting, sent = sent, onOpen = {})
                    },
                )
            }
        }
    }

    @Test
    @Config(shadows = [AutofillChoice::class, SignedPackages::class])
    fun `settings, an identity and a note`() {
        val model = openVault()
        AutofillChoice.isSupported = true
        AutofillChoice.isOurs = true
        SignedPackages.signers["com.android.chrome"] = SignedPackages.ChromeRelease
        ScreenRenderer.drawEverywhere("vault-settings") { SettingsScreen(model.settingsModel) {} }
        for ((name, state) in listOf(
            "on" to AutofillState(on = true, hasChrome = true, inChrome = true),
            "off" to AutofillState(on = false, hasChrome = true, inChrome = false),
            "no-chrome" to AutofillState(on = true, hasChrome = false, inChrome = null),
        )) {
            for ((size, fontScale) in listOf("" to 1f, "-huge" to 2f)) {
                ScreenRenderer.drawEverywhere("settings-autofill-$name$size", fontScale = fontScale) {
                    Box(Modifier.padding(Metrics.Space.GUTTER.dp)) { AutofillSection(state, onAndroid = {}, onChrome = {}) }
                }
            }
        }

        model.save(item(ItemPayload.Identity(
            "Passport",
            firstName = "Ayşe",
            lastName = "Yılmaz",
            email = "ayse@example.com",
            phone = "+90 555 000 00 00",
            address = "Bağdat Cd. 12, İstanbul",
            company = "Demo A.Ş.",
        )))
        ScreenRenderer.drawEverywhere("vault-detail-identity") {
            ItemDetailScreen(
                model.itemsModel,
                model.items.first { it.payload.title == "Passport" },
                onEdit = {}, onOpen = {}, onBack = {},
            )
        }
        ScreenRenderer.drawEverywhere("vault-detail-note") {
            ItemDetailScreen(
                model.itemsModel,
                model.items.first { it.payload.title == "Wi-Fi" },
                onEdit = {}, onOpen = {}, onBack = {},
            )
        }
    }

    @Test
    fun `the drawer, the generator and what this is`() {
        val model = openVault()
        ScreenRenderer.drawEverywhere("vault-drawer") { VaultShell(model.itemsModel, initialDrawer = DrawerValue.Open) }
        ScreenRenderer.drawEverywhere("vault-generator") { GeneratorScreen(onBack = {}, clearAfterSeconds = 30) }
        ScreenRenderer.drawEverywhere("vault-about") { AboutScreen(onBack = {}) }
    }

    @Test
    fun `an entry and the lock screen`() {
        val model = openVault()
        val login = model.items.first { it.payload.title == "GitHub" }
        ScreenRenderer.drawEverywhere("vault-detail-login") {
            ItemDetailScreen(model.itemsModel, login, onEdit = {}, onOpen = {}, onBack = {})
        }
        model.lock()
        ScreenRenderer.drawEverywhere("vault-locked") { LockScreen(model.unlockModel) }
        ScreenRenderer.drawEverywhere("vault-locked-huge", fontScale = 2f) { LockScreen(model.unlockModel) }
        ScreenRenderer.drawEverywhere("fill-locked") { LockScreen(model.unlockModel, onClose = {}) }
        ScreenRenderer.drawEverywhere("fill-locked-huge", fontScale = 2f) { LockScreen(model.unlockModel, onClose = {}) }
    }

    @Test
    fun `the first screen anyone sees, and the one after a refusal`() {
        val empty = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)
        ScreenRenderer.drawEverywhere("vault-create") { CreateVaultScreen(empty.unlockModel) }

        val model = openVault()
        model.lock()
        model.unlock("not the passphrase")
        ScreenRenderer.drawEverywhere("vault-locked-refused") { LockScreen(model.unlockModel) }
    }

    @Test
    fun `the question an older copy of the vault asks`() {
        // The file as it was before the last save (ADR-0014).
        val vaultFile = java.io.File(RuntimeEnvironment.getApplication().filesDir, "vault.pmvault")
        val model = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)
        model.create("correct horse battery staple")
        val oldCopy = vaultFile.readBytes()
        model.save(item(ItemPayload.Login("GitHub", username = "ayse", password = SecretText.of("hunter2"))))
        model.lock()
        vaultFile.writeBytes(oldCopy)
        model.unlock("correct horse battery staple")
        assertEquals(true, model.unlockModel.olderCopy != null)
        ScreenRenderer.drawEverywhere("vault-locked-older-copy") { LockScreen(model.unlockModel) }
        ScreenRenderer.drawEverywhere("fill-locked-older-copy-huge", fontScale = 2f) {
            LockScreen(model.unlockModel, onClose = {})
        }
    }
}
