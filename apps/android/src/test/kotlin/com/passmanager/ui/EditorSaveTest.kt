package com.passmanager.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import com.passmanager.app.AppModel
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.Route
import com.passmanager.app.save
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.ScreenRenderer
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The editor's two save buttons, and what the owner sees when a save does not happen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorSaveTest {

    @get:Rule
    val rule = createComposeRule()

    private fun openVault(): AppHost {
        val app = AppHost(rule).apply { launch() }
        app.model.create("correct horse battery staple")
        rule.waitForIdle()
        assertEquals(AppModel.Phase.Unlocked, app.model.phase, app.model.failure)
        return app
    }

    private fun saveWithCheckMark() {
        rule.onNode(buttonNamed("Save entry")).performClick()
        rule.waitForIdle()
    }

    @Test
    fun `R-BANK-04 card saved with the check mark is linked to the bank it was added from`() {
        val app = openVault()
        val bank = VaultItem(id = ItemId.random(), createdAt = 1, updatedAt = 1, payload = ItemPayload.Bank("Demo Bank"))
        app.model.save(bank)
        app.model.open(Route.Editor(id = null, startAs = ItemCategory.CARD, forBank = bank.id.value))
        rule.waitForIdle()

        app.edit.title("Visa")
        app.edit.cardNumber("4111111111111111")
        app.edit.cardExpiry("1229")
        saveWithCheckMark()

        val card = app.model.items.single { it.payload.title == "Visa" }
        val linked = app.model.items.single { it.id == bank.id }.payload as ItemPayload.Bank
        assertEquals(listOf(card.id), linked.cardIds)
    }

    @Test
    fun `R-BANK-04 a card stays linked when the bank was being edited while it was written`() {
        val app = openVault()
        val bank = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, ItemPayload.Bank("Demo Bank", accountNumber = SecretText.of("12345")))
        app.model.save(bank)
        app.model.open(Route.Editor(bank.id.value))
        rule.waitForIdle()
        app.edit.title("Demo Bank 2")
        app.model.open(Route.Editor(id = null, startAs = ItemCategory.CARD, forBank = bank.id.value))
        rule.waitForIdle()
        app.edit.title("Visa")
        app.edit.cardNumber("4111111111111111")
        app.edit.cardExpiry("1229")
        saveWithCheckMark()

        saveWithCheckMark()

        val card = app.model.items.single { it.payload.title == "Visa" }
        val saved = app.model.items.single { it.id == bank.id }.payload as ItemPayload.Bank
        assertEquals("Demo Bank 2", saved.title)
        assertEquals(listOf(card.id), saved.cardIds)
    }

    @Test
    fun `R-FLOW-07 save the vault refuses is said on screen and the editor stays open`() {
        val app = openVault()
        app.model.open(Route.Editor(id = null, startAs = ItemCategory.NOTE))
        rule.waitForIdle()
        app.edit.title("Wi-Fi")
        app.edit.note("Lovelace-5G")

        // The real store, refused by the filesystem: nothing in the vault's directory can be created.
        val files = RuntimeEnvironment.getApplication().filesDir
        files.setWritable(false)
        try {
            saveWithCheckMark()
        } finally {
            files.setWritable(true)
        }

        val failure = requireNotNull(app.model.failure) { "the refused save reported nothing" }
        rule.onNode(hasText(failure)).assertIsDisplayed()
        rule.onNode(textFieldNamed("Title")).assertIsDisplayed()
        assertTrue(app.model.items.none { it.payload.title == "Wi-Fi" })
    }
}
