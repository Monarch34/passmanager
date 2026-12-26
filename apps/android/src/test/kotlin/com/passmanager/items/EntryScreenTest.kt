package com.passmanager.items

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.passmanager.app.Root
import com.passmanager.app.Route
import com.passmanager.app.create
import com.passmanager.app.save
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.layoutsOf
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What an open entry hands on: a card's numbers to the clipboard, a login's address to the browser. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EntryScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val visa = ItemPayload.Card(
        "Visa",
        cardNumber = SecretText.of("4111 1111 1111 1111"),
        cardCvc = SecretText.of("123"),
        cardExpiry = "1229",
    )

    // At a phone's own density: at one pixel to the dp, a shift this small is rounded away.
    @Config(qualifiers = "w411dp-h891dp-420dpi")
    @Test
    fun `R-FLOW-34 showing a hidden value moves nothing`() {
        open(ItemPayload.Login("GitHub", username = "ayse", password = SecretText.of("correct horse")))
        fun top() = rule.onNode(hasText("Password")).fetchSemanticsNode().boundsInRoot
        val hidden = top()

        rule.onNode(buttonNamed("Show the password")).performClick()

        rule.onNode(hasText("correct horse")).assertIsDisplayed()
        assertEquals(hidden, top())
    }

    private fun open(payload: ItemPayload, textSize: Float = 1f, browser: (String) -> Unit = {}): AppHost {
        val handler = object : UriHandler {
            override fun openUri(uri: String) = browser(uri)
        }
        val app = AppHost(rule)
        val entry = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload)
        app.model.create("correct horse battery staple")
        app.model.save(entry)
        app.model.open(Route.Entry(entry.id.value))
        rule.setContent {
            CompositionLocalProvider(
                LocalUriHandler provides handler,
                LocalDensity provides Density(LocalDensity.current.density, textSize),
            ) { PassManagerTheme { Root(app.model) } }
        }
        return app
    }

    private fun press(button: String) {
        rule.onNode(buttonNamed(button)).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun assertCopiedAsSecret(text: String) {
        val clip = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals(text, clip.getItemAt(0).text)
        assertTrue(clip.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
    }

    @Test
    fun `R-CLIPBOARD-05 a card's number is copied as a secret of bare digits by the round button under the card`() {
        open(visa)
        press("Copy card number")
        assertCopiedAsSecret("4111111111111111")
    }

    @Test
    fun `R-CLIPBOARD-05 a card's expiry is copied as a secret by the round button under the card`() {
        open(visa)
        press("Copy expiry date")
        assertCopiedAsSecret("12/29")
    }

    @Test
    fun `R-CLIPBOARD-05 a card's security code is copied as a secret by the round button under the card`() {
        open(visa)
        press("Copy security code")
        assertCopiedAsSecret("123")
    }

    @Test
    fun `R-ACCESS-06 the words under a card's round buttons are whole at the largest text size`() {
        open(visa, textSize = 2f)
        for (words in listOf("Show", "Number", "Expiry", "CVC")) {
            // "CVC" is also on the card, saying what is on its back.
            val drawn = rule.layoutsOf(words)
            assertTrue(drawn.isNotEmpty(), "“$words” is not drawn")
            assertTrue(drawn.none { it.isLineEllipsized(0) }, "“$words” is cut short")
        }
    }

    /** Everything the page says to a screen reader; with what is [drawn] and kept from one, too. */
    private fun said(drawn: Boolean = false): String =
        rule.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = drawn)
            .fetchSemanticsNodes().joinToString("\n") { node ->
                val words = node.config.getOrElse(SemanticsProperties.Text) { emptyList() } +
                    node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } +
                    node.config.getOrNull(SemanticsActions.OnClick)?.label
                words.joinToString(" ")
            }

    private fun turn(to: String) {
        rule.onNode(SemanticsMatcher("turns $to") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "turn $to" })
            .performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test
    fun `R-CARD-04 a touch turns the card to its back and another to its front, and opens nothing`() {
        open(visa)
        turn("over to the security code")
        rule.onNode(hasText("Security code (CVC)"), useUnmergedTree = true).assertIsDisplayed()
        assertFalse("Card number ending in" in said(), "the front is still read out behind the back")
        assertFalse("123" in said(drawn = true))

        turn("to the front")
        rule.onNode(hasText("Security code (CVC)"), useUnmergedTree = true).assertDoesNotExist()
        assertTrue("Card number ending in 1111" in said())
    }

    @Test
    fun `R-CARD-04 a card has nothing to turn for when its code is on the front or it has none`() {
        val app = open(visa.copy(cardNumber = SecretText.of("378282246310005"), cardCvc = SecretText.of("1234")))
        assertFalse("turn over" in said(), "an Amex turns")

        val codeless = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, visa.copy(cardCvc = SecretText.of("")))
        app.model.save(codeless)
        app.model.open(Route.Entry(codeless.id.value))
        rule.waitForIdle()
        assertTrue("Card number ending in 1111" in said())
        assertFalse("turn over" in said(), "a card without a code turns")
    }

    @Test
    fun `R-CARD-05 a closed card says neither its number nor its code, whichever side is up`() {
        open(visa)
        repeat(2) { side ->
            val words = said(drawn = true)
            for (secret in listOf("4111", "1111 1111", "123")) assertFalse(secret in words, "“$secret” is said while closed")
            if (side == 0) turn("over to the security code")
        }
    }

    @Test
    fun `R-CARD-05 one button opens both sides, and the card is closed when the page is come back to`() {
        val app = open(visa)
        press("Show the card's details")
        assertTrue("4111" in said())
        turn("over to the security code")
        assertTrue("123" in said())

        val page = app.model.route
        app.model.back()
        rule.waitForIdle()
        app.model.open(page)
        rule.waitForIdle()
        assertTrue("Card number ending in 1111" in said(), "the page opens on the front")
        assertFalse("4111" in said(drawn = true))
        rule.onNode(buttonNamed("Show the card's details")).assertExists()
    }

    private fun login(address: String) = ItemPayload.Login("Bank", password = SecretText.of("hunter2"), address = address)

    @Test
    fun `R-FLOW-14 the browser is handed the site when its button is pressed`() {
        val opened = ArrayList<String>()
        open(login("example.com/login"), browser = { opened += it })
        press("Open the site")
        assertEquals(listOf("https://example.com/login"), opened.toList())
    }

    @Test
    fun `R-FLOW-14 the owner is told when no application can open the site`() {
        open(login("example.com"), browser = { throw IllegalArgumentException("no activity") })
        press("Open the site")
        rule.onNode(hasText("No app on this phone can open that address.")).assertIsDisplayed()
    }

    @Test
    fun `R-FLOW-32 a hidden note is read by tapping its page`() {
        open(ItemPayload.Note("Home Wi-Fi", notes = SecretText.of("Router label, back side.")))
        rule.onNode(hasText("Router label, back side.")).assertDoesNotExist()

        press("Hidden. Tap to read it.")

        rule.onNode(hasText("Router label, back side.")).assertExists()
    }
}
