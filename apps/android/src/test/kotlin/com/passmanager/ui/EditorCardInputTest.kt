package com.passmanager.ui

import android.view.View
import android.view.ViewGroup
import android.widget.NumberPicker
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.passmanager.app.Route
import com.passmanager.app.create
import com.passmanager.app.items
import com.passmanager.design.CardFaces
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.draws
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.layoutsOf
import com.passmanager.tools.raiseKeyboard
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val CodeRule = "Security codes are 3 or 4 digits."

/** What a card's form does with what is typed or pasted into it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorCardInputTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun editor(kind: ItemCategory, existing: ItemPayload? = null): AppHost {
        val app = AppHost(rule).apply { launch() }
        app.model.create("correct horse battery staple")
        rule.waitForIdle()
        val item = existing?.let { VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload = it) }
        if (item != null) app.model.itemsModel.save(item)
        rule.waitForIdle()
        app.model.open(Route.Editor(id = item?.id?.value, startAs = kind.takeIf { item == null }))
        rule.waitForIdle()
        return app
    }

    private fun AppHost.fillCard() {
        edit.title("Bonus")
        edit.cardNumber("4111111111111111")
    }

    private fun AppHost.savedCard(): ItemPayload.Card {
        rule.onNode(buttonNamed("Save entry")).performClick()
        rule.waitForIdle()
        return model.items.single().payload as ItemPayload.Card
    }

    private fun press(name: String) {
        rule.onNode(buttonNamed(name)).performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test
    fun `R-CARD-03 a number holding more than digits is kept as it is when another field is edited`() {
        val written = "4111 1111 1111 1111 (ek kart 2)"
        val app = editor(ItemCategory.CARD, ItemPayload.Card("Bonus", cardNumber = SecretText.of(written), cardExpiry = "1229"))
        app.edit.title("Bonus Gold")

        val saved = app.savedCard()
        assertEquals("Bonus Gold", saved.title)
        assertEquals(written, saved.cardNumber.reveal { it })
    }

    @Test
    fun `R-CARD-08 the card takes the bank's colour when the title typed for it is a bank`() {
        val app = editor(ItemCategory.CARD)
        rule.onNode(buttonNamed("Card colour 1 of 6")).assertExists()
        app.edit.title("Akbank")
        rule.onNode(buttonNamed("The bank's own colour")).assertExists()
        app.edit.title("Akbank something")
        rule.onNode(buttonNamed("Card colour 1 of 6")).assertExists()
    }

    @Test
    fun `R-CARD-06 the form gives a card the bank its page does when one of two that list it is unknown`() {
        val daily = VaultItem(ItemId.random(), 1, 1, ItemPayload.Card("Daily"))
        val app = AppHost(rule).apply { launch() }
        app.model.create("correct horse battery staple")
        rule.waitForIdle()
        app.model.itemsModel.save(daily)
        for (bank in listOf("Aaa Credit Union", "Akbank")) {
            app.model.itemsModel.save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Bank(bank, cardIds = listOf(daily.id))))
            rule.waitForIdle()
        }
        app.model.open(Route.Editor(id = daily.id.value))
        rule.waitForIdle()
        rule.onNode(buttonNamed("The bank's own colour")).assertExists()
    }

    @Test
    fun `R-CARD-08 the small card reads a number written with words as the card's page does`() {
        editor(ItemCategory.CARD, ItemPayload.Card("Travel", cardNumber = SecretText.of("Amex 3782 822463 10005"), cardCvc = SecretText.of("1234")))
        rule.onNode(textFieldNamed("Security code (CVC)")).performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()
        assertEquals(0, stripePixels(), "an Amex turned to a back it does not have")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun `R-CARD-08 every colour answers a finger on the narrowest phone`() {
        editor(ItemCategory.CARD)
        for (n in 1..6) {
            rule.onNode(buttonNamed("Card colour $n of 6")).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun `R-CARD-08 the small card shows its back while the security code is typed`() {
        editor(ItemCategory.CARD)
        assertEquals(0, stripePixels())
        rule.onNode(textFieldNamed("Security code (CVC)")).performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()
        assertTrue(stripePixels() > 100, "the magnetic stripe is not drawn")
        rule.onNode(textFieldNamed("Cardholder")).performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()
        assertEquals(0, stripePixels())
    }

    /** How much of the screen is in the colour only a card's magnetic stripe is. */
    private fun stripePixels(): Int {
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        return pixels.buffer.count { it == CardFaces.STRIPE.toInt() }
    }

    @Test
    fun `R-CARD-02 a pasted expiry with a whole year is stored as four digits`() {
        val app = editor(ItemCategory.CARD)
        app.fillCard()
        app.edit.cardExpiry("12/2028")

        assertEquals("1228", app.savedCard().cardExpiry)
    }

    @Test
    fun `R-CARD-02 an expiry stored with its slash is drawn with one when it is edited`() {
        editor(
            ItemCategory.CARD,
            ItemPayload.Card(title = "Bonus", cardNumber = SecretText.of("4111111111111111"), cardExpiry = "12/29"),
        )

        rule.onNode(textFieldNamed("Expiry")).performScrollTo().assert(draws("12/29"))
    }

    /** One key at a time, where the cursor is, as a hand types it. */
    private fun type(field: String, keys: String) {
        rule.onNode(textFieldNamed(field)).performScrollTo()
        for (key in keys) {
            rule.onNode(textFieldNamed(field)).performTextInput(key.toString())
            rule.waitForIdle()
        }
    }

    @Test
    fun `R-CARD-02 the date is typed as printed, and its last digit moves on to the security code`() {
        editor(ItemCategory.CARD)
        type("Expiry", "4")
        rule.onNode(textFieldNamed("Expiry")).assert(draws("04/"))
        type("Expiry", "28")

        rule.onNode(textFieldNamed("Expiry")).assert(draws("04/28"))
        rule.onNode(textFieldNamed("Security code (CVC)")).assertIsFocused()
    }

    @Test
    fun `R-CARD-02 a year typed in full stays in its field until its last digit`() {
        editor(ItemCategory.CARD)
        type("Expiry", "12202")
        rule.onNode(textFieldNamed("Expiry")).assertIsFocused()
        type("Expiry", "8")

        rule.onNode(textFieldNamed("Expiry")).assert(draws("12/28"))
        rule.onNode(textFieldNamed("Security code (CVC)")).assertIsFocused()
    }

    @Test
    fun `R-CARD-02 a month that does not exist is said while it is typed`() {
        editor(ItemCategory.CARD)
        type("Expiry", "13")

        rule.onNode(hasText("There is no month 13.")).assertExists()
    }

    @Test
    fun `R-CARD-02 the month and year rollers start at this month, which the field says at once, and turn it`() {
        val app = editor(ItemCategory.CARD)
        app.fillCard()
        press("Choose the month and year")
        val (month, year) = rollers()
        val now = YearMonth.now()
        assertEquals(now.monthValue to now.year % 100, month.value to year.value)
        rule.onNode(textFieldNamed("Expiry")).assert(draws("%02d/%02d".format(month.value, year.value)))

        month.turnTo(8)
        year.turnTo(29)

        assertEquals("0829", app.savedCard().cardExpiry)
    }

    @Test
    fun `R-CARD-02 the rollers start at the date that is typed, one that has passed too`() {
        val app = editor(ItemCategory.CARD)
        app.edit.cardExpiry("0321")
        press("Choose the month and year")

        assertEquals(listOf(3, 21), rollers().map { it.value })
    }

    @Test
    fun `R-CARD-02 the rollers stay when the keyboard goes to one of them`() {
        editor(ItemCategory.CARD)
        press("Choose the month and year")

        rule.runOnUiThread { assertTrue(rollers().first().requestFocus()) }
        rule.waitForIdle()

        assertEquals(2, rollers().size)
    }

    @Test
    fun `R-CARD-02 the rollers go when the keyboard comes`() {
        editor(ItemCategory.CARD)
        press("Choose the month and year")

        rule.raiseKeyboard(300.dp)

        assertEquals(0, rollers().size)
    }

    @Test
    fun `R-CARD-02 a security code is called too short once it is left and not while it is typed`() {
        editor(ItemCategory.CARD)
        type("Security code (CVC)", "1")
        rule.onNode(hasText(CodeRule)).assertDoesNotExist()

        rule.onNode(textFieldNamed("Cardholder")).performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNode(hasText(CodeRule)).assertExists()
    }

    private fun rollers(): List<NumberPicker> {
        fun View.all(): Sequence<View> = sequence {
            yield(this@all)
            if (this@all is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).all())
        }
        return rule.activity.window.decorView.all().filterIsInstance<NumberPicker>().toList()
    }

    private fun NumberPicker.turnTo(value: Int) {
        rule.runOnUiThread { shadowOf(this).onValueChangeListener.onValueChange(this, this.value, value) }
        rule.waitForIdle()
    }

    @Test
    fun `R-CARD-03 a card number is grouped, longer than sixteen digits too, and a wrong one is said and saved`() {
        val app = editor(ItemCategory.CARD)
        app.fillCard()
        app.edit.cardExpiry("1228")
        app.edit.cardNumber("6304 0000 0000 0000 000")
        rule.onNode(textFieldNamed("Number")).assert(draws("6304 0000 0000 0000 000"))
        rule.onNode(hasText("check digit", substring = true)).assertDoesNotExist()

        app.edit.cardNumber("4111 1111 1111 1112")
        rule.onNode(hasText("check digit", substring = true)).assertExists()
        assertEquals("4111111111111112", app.savedCard().cardNumber.reveal { it })
    }

    @Test
    fun `R-CARD-02 a card's fields stand in the order they are read off it`() {
        editor(ItemCategory.CARD)
        val tops = listOf("Number", "Expiry", "Security code (CVC)", "Cardholder")
            .map { rule.onNode(textFieldNamed(it)).fetchSemanticsNode().positionInRoot.y }

        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun `R-CARD-01 an app typed but not added is saved with the card`() {
        val app = editor(ItemCategory.CARD)
        app.fillCard()
        app.edit.cardExpiry("1229")
        rule.onNode(textFieldNamed("Add an app or site")).performScrollTo().performTextReplacement("Netflix")

        assertEquals(listOf("Netflix"), app.savedCard().linkedApps)
    }

    @Test
    fun `R-CARD-01 the keyboard's own key adds the app that was typed`() {
        val app = editor(ItemCategory.CARD)
        rule.onNode(textFieldNamed("Add an app or site")).performScrollTo().performTextReplacement("Netflix")
        rule.onNode(textFieldNamed("Add an app or site")).performImeAction()
        rule.waitForIdle()

        app.edit.showsLinkedApp("Netflix")
    }

    @Test
    fun `R-FLOW-21 a security code can be read while it is typed`() {
        editor(ItemCategory.CARD)
        rule.onNode(textFieldNamed("Security code (CVC)")).performScrollTo().performTextReplacement("123")
        press("Show the security code")

        rule.onNode(textFieldNamed("Security code (CVC)")).assert(draws("123"))
    }

    @Test
    fun `R-FLOW-21 an account number can be read while it is typed`() {
        val app = editor(ItemCategory.BANK)
        app.edit.account("TR33 0006")
        press("Show the account number")

        rule.onNode(textFieldNamed("Account")).assert(draws("TR33 0006"))
        // As on its page, in letters that tell a capital I from a small l.
        assertEquals(FontFamily.Monospace, rule.layoutsOf(textFieldNamed("Account")).single().layoutInput.style.fontFamily)
    }

    @Test
    fun `R-BANK-05 an iban is drawn in fours, and a wrong one is said and still saved`() {
        val app = editor(ItemCategory.BANK)
        app.edit.title("Vadesiz")
        app.edit.account("TR330006100519786457841362")
        rule.onNode(hasText("check digits", substring = true)).assertExists()
        press("Show the account number")
        rule.onNode(textFieldNamed("Account")).assert(draws("TR33 0006 1005 1978 6457 8413 62"))
        app.edit.save()

        val bank = app.model.items.single().payload as ItemPayload.Bank
        assertEquals("TR330006100519786457841362", bank.accountNumber.reveal { it })
    }
}
