package com.passmanager.unlock

import kotlin.test.assertEquals
import com.passmanager.app.AppModel
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.textFieldNamed
import com.passmanager.settings.PassphraseSheet
import com.passmanager.tools.ScreenRenderer
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test

/** R-VAULT-13 on the phone: every prompt where a passphrase is chosen holds it to the core's floor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PassphraseFloorScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val fourteen = "fourteen chars"
    private val fifteen = "fifteen chars!!"

    private fun type(field: String, text: String) {
        rule.onNode(textFieldNamed(field)).performScrollTo().performTextReplacement(text)
    }

    private val submitted = mutableListOf<String>()

    private fun press(button: String) = rule.onNode(buttonNamed(button)).performClick()

    /** The field says the rule as an error, which it does not while the passphrase is only unfinished. */
    private fun saysItIsTooShort(field: String) = rule.onNode(
        textFieldNamed(field) and SemanticsMatcher.expectValue(SemanticsProperties.Error, "At least 15 characters, 1 to go."),
    ).assertExists()

    private fun createScreenWith(passphrase: String): AppHost {
        val app = AppHost(rule)
        app.launch()
        type("Passphrase", passphrase)
        type("Confirm passphrase", passphrase)
        return app
    }

    private fun sheetWith(confirm: String, passphrase: String, askCurrent: Boolean) {
        rule.setContent {
            PassphraseSheet(
                title = "Passphrase",
                body = "",
                confirm = confirm,
                onCancel = {},
                onSubmit = { _, chosen -> submitted += chosen },
                askCurrent = askCurrent,
            )
        }
        if (askCurrent) type("Current passphrase", "8 chars!")
        type(if (askCurrent) "New passphrase" else "Passphrase", passphrase)
        type("Confirm passphrase", passphrase)
    }

    @Test
    fun `R-VAULT-13 Create vault says why when the passphrase has 14 characters`() {
        val app = createScreenWith(fourteen)
        rule.onNode(buttonNamed("Create vault")).performScrollTo()
        press("Create vault")
        saysItIsTooShort("Passphrase")
        assertEquals(AppModel.Phase.Empty, app.model.phase)
    }

    @Test
    fun `R-VAULT-13 the create screen says at least 15 characters when the passphrase is shorter`() {
        createScreenWith(fourteen)
        rule.onNode(hasText("At least 15 characters, 1 to go.")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `R-VAULT-13 a passphrase of 15 characters creates the vault`() {
        val app = createScreenWith(fifteen)
        rule.onNode(buttonNamed("Create vault")).performScrollTo()
        press("Create vault")
        assertEquals(AppModel.Phase.Unlocked, app.model.phase)
    }

    @Test
    fun `R-VAULT-13 Change says why when the new passphrase has 14 characters`() {
        sheetWith("Change", fourteen, askCurrent = true)
        press("Change")
        saysItIsTooShort("New passphrase")
        assertEquals(emptyList(), submitted)
    }

    @Test
    fun `R-VAULT-13 Change takes a new passphrase of 15 characters when the current one has 8`() {
        sheetWith("Change", fifteen, askCurrent = true)
        press("Change")
        assertEquals(listOf(fifteen), submitted)
    }

    @Test
    fun `R-VAULT-13 Export says why when the export passphrase has 14 characters`() {
        sheetWith("Export", fourteen, askCurrent = false)
        press("Export")
        saysItIsTooShort("Passphrase")
        assertEquals(emptyList(), submitted)
    }

    @Test
    fun `R-FLOW-09 an empty passphrase form names each field when its button is pressed`() {
        sheetWith("Change", "", askCurrent = true)
        type("Current passphrase", "")
        press("Change")
        rule.onNode(hasText("Enter your current passphrase.")).assertExists()
        rule.onNode(textFieldNamed("Current passphrase")).assertIsFocused()
        assertEquals(emptyList(), submitted)
    }

    @Test
    fun `R-FLOW-09 a backup's passphrase is asked for when Open is pressed without it`() {
        rule.setContent {
            PassphraseSheet("Open backup file", "", "Open", onCancel = {}, onSubmit = { _, typed -> submitted += typed }, repeated = false)
        }
        press("Open")
        rule.onNode(hasText("Enter the file's passphrase.")).assertExists()
        rule.onNode(textFieldNamed("Passphrase")).assertIsFocused()
        assertEquals(emptyList(), submitted)
    }
}
