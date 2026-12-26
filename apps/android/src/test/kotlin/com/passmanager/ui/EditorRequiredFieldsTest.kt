package com.passmanager.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.passmanager.app.AppModel
import com.passmanager.app.Route
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.domain.item.ItemCategory
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.ScreenRenderer
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the editor will not save without, and how it says so. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorRequiredFieldsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun editorFor(kind: ItemCategory?): AppHost {
        val app = AppHost(rule).apply { launch() }
        app.model.create("correct horse battery staple")
        rule.waitForIdle()
        assertEquals(AppModel.Phase.Unlocked, app.model.phase, app.model.failure)
        app.model.open(Route.Editor(id = null, startAs = kind))
        rule.waitForIdle()
        return app
    }

    private fun pressSave() {
        rule.onNode(buttonNamed("Save entry")).performClick()
        rule.waitForIdle()
    }

    private fun AppHost.saved(title: String) = model.items.singleOrNull { it.payload.title == title }

    @Test
    fun `R-FLOW-08 a login is not saved without its password`() {
        val app = editorFor(ItemCategory.LOGIN)
        app.edit.title("GitHub")

        pressSave()
        assertTrue(app.model.items.isEmpty(), "a login without a password was saved")
        rule.onNode(textFieldNamed("Title")).assertIsDisplayed()

        app.edit.password("plum-orbit-candle")
        pressSave()
        assertTrue(app.saved("GitHub") != null, "the login was not saved once its password was there")
    }

    @Test
    fun `R-FLOW-08 a card is not saved without a whole number and a real expiry`() {
        val app = editorFor(ItemCategory.CARD)
        app.edit.title("Visa")
        app.edit.cardNumber("4111")
        app.edit.cardExpiry("1329")

        pressSave()
        assertTrue(app.model.items.isEmpty(), "a card with half a number and month 13 was saved")

        app.edit.cardNumber("4111111111111111")
        app.edit.cardExpiry("1229")
        pressSave()
        assertTrue(app.saved("Visa") != null, "the card was not saved once it was complete")
    }

    @Test
    fun `R-FLOW-08 a note is not saved without its text`() {
        val app = editorFor(ItemCategory.NOTE)
        app.edit.title("Wi-Fi")

        pressSave()
        assertTrue(app.model.items.isEmpty(), "an empty note was saved")

        app.edit.note("Lovelace-5G")
        pressSave()
        assertTrue(app.saved("Wi-Fi") != null)
    }

    @Test
    fun `R-FLOW-08 an identity is not saved without a first name`() {
        val app = editorFor(ItemCategory.IDENTITY)
        app.edit.entryName("Passport")

        pressSave()
        assertTrue(app.model.items.isEmpty(), "an identity with no name was saved")

        app.edit.firstName("Ada")
        pressSave()
        assertTrue(app.saved("Passport") != null)
    }

    @Test
    fun `R-FLOW-08 an identity left without a name for the entry is saved under the person's`() {
        val app = editorFor(ItemCategory.IDENTITY)
        app.edit.firstName("Ada")
        app.edit.lastName("Lovelace")

        pressSave()
        assertTrue(app.saved("Ada Lovelace") != null, "the identity was not saved under the person's name")
    }

    @Test
    fun `R-FLOW-08 an account is not saved without its number`() {
        val app = editorFor(ItemCategory.BANK)
        app.edit.title("Ziraat")

        pressSave()
        assertTrue(app.model.items.isEmpty(), "an account with no number was saved")

        app.edit.account("TR33 0006 1005 1978 6457 8413 26")
        pressSave()
        assertTrue(app.saved("Ziraat") != null)
    }

    @Test
    fun `R-FLOW-09 each gap is named under its field and the cursor goes to the first`() {
        val app = editorFor(ItemCategory.CARD)
        app.edit.title("Visa")
        app.edit.cardNumber("4111")

        pressSave()

        rule.onNodeWithText("A card number has 12 to 19 digits.").assertExists()
        rule.onNodeWithText("Enter the month and year it expires.").assertExists()
        rule.onNode(textFieldNamed("Number")).assertIsFocused()

        app.edit.cardNumber("4111111111111111")
        rule.waitForIdle()
        rule.onNodeWithText("A card number has 12 to 19 digits.").assertDoesNotExist()
        rule.onNodeWithText("Enter the month and year it expires.").assertExists()
    }

    @Test
    fun `R-FLOW-09 an empty title is named too, before the rest`() {
        val app = editorFor(ItemCategory.NOTE)

        pressSave()

        rule.onNodeWithText("Give this entry a title.").assertExists()
        rule.onNodeWithText("Write the note.").assertExists()
        rule.onNode(textFieldNamed("Title")).assertIsFocused()
        assertTrue(app.model.items.isEmpty())
    }

    @Test
    fun `R-FLOW-09 no gap is named when another kind is chosen after Save found one`() {
        val app = editorFor(kind = null)
        pressSave()

        app.edit.kind("Note")

        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)).assertCountEquals(0)
    }
}
