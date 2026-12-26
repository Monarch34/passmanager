package com.passmanager.desktop.safe.items

import androidx.compose.ui.input.key.Key
import com.passmanager.desktop.tools.Fixtures
import com.passmanager.desktop.tools.PressedScreen
import com.passmanager.desktop.ui.components.expiryStored
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A card typed into the local safe's editor the way people write one. */
class CardFieldsTest {

    private var saved: VaultItem? = null
    private val card get() = saved?.payload as ItemPayload.Card?
    private val fields = EditableFields(null)
    private val screen = PressedScreen(Width, Height) {
        EditItemPane(Fixtures.openVault(emptyList()).entries, fields, onCancel = {}, onSaved = { saved = it })
    }.apply {
        click("Card")
        focus("Title")
        type("Visa")
    }

    @AfterTest
    fun tearDown() = screen.close()

    @Test
    fun `R-DESKTOP-21 the expiry is four digits when a year of four is typed`() = expiry("12/2028", "12/28", "1228")

    @Test
    fun `R-DESKTOP-21 the expiry is drawn with its slash when only digits are typed`() = expiry("1228", "12/28", "1228")

    @Test
    fun `R-DESKTOP-21 the month gets its zero when it starts with a digit from 2 to 9`() = expiry("528", "05/28", "0528")

    @Test
    fun `R-DESKTOP-21 the month gets its zero when a slash follows one digit`() = expiry("1/28", "01/28", "0128")

    @Test
    fun `R-DESKTOP-21 the expiry is four digits when a year of four is pasted`() {
        for ((pasted, stored) in listOf("12/2028" to "1228", "5/28" to "0528", "05 / 2031" to "0531")) {
            screen.focus("Expiry")
            screen.paste(pasted)
            screen.click("Save")
            assertEquals(stored, card?.cardExpiry)
            screen.focus("Expiry")
            repeat(stored.length) { screen.key(Key.Backspace) }
        }
    }

    @Test
    fun `R-DESKTOP-21 the keyboard moves on when the expiry is whole`() {
        screen.focus("Expiry")
        screen.type("122")
        assertEquals("Expiry", screen.focused())
        screen.type("8")
        assertEquals("Security code (CVC)", screen.focused())
    }

    @Test
    fun `R-DESKTOP-21 the month is said to be wrong when its second digit is typed`() {
        screen.focus("Expiry")
        screen.type("1")
        assertFalse(screen.shows(WrongMonth))
        screen.type("3")
        assertTrue(screen.shows(WrongMonth))
    }

    @Test
    fun `R-DESKTOP-21 the card is not saved when its expiry is not a month and a year`() {
        screen.focus("Expiry")
        screen.type("12/2")
        screen.click("Save")
        assertNull(saved)
        assertTrue(screen.shows(NotWhole))
        assertEquals("Expiry", screen.focused())
        screen.type("8")
        screen.click("Save")
        assertEquals("1228", card?.cardExpiry)
    }

    @Test
    fun `R-DESKTOP-21 the card is saved when no expiry is typed`() {
        screen.click("Save")
        assertEquals("", card?.cardExpiry)
    }

    @Test
    fun `R-DESKTOP-21 the expiry of an older entry is read as it was meant when it was stored as typed`() {
        for ((stored, shown) in listOf("12/2028" to "12/28", "1228" to "12/28", "in December" to "in December")) {
            val old = VaultItem(ItemId.random(), createdAt = 0, updatedAt = 0, ItemPayload.Card("Visa", cardExpiry = stored))
            val entries = Fixtures.openVault(listOf(old)).entries
            PressedScreen(Width, Height) { ItemDetailPane(entries, old, {}, {}, onBack = null, onDeleted = {}) }
                .use { assertTrue(it.shows(shown), "$stored in the entry") }
            val fields = EditableFields(old)
            PressedScreen(Width, Height) { EditItemPane(entries, fields, onCancel = {}, onSaved = {}) }
                .use { assertEquals(shown, it.textIn("Expiry"), "$stored in the editor") }
        }
    }

    @Test
    fun `R-DESKTOP-22 the card number is digits when it is pasted with spaces`() {
        screen.focus("Number")
        screen.paste("6304 0000 0000 0000 123")
        screen.click("Show the card number")
        assertEquals("6304 0000 0000 0000 123", screen.textIn("Number"))
        screen.click("Save")
        assertEquals("6304000000000000123", card?.cardNumber?.reveal { it })
    }

    @Test
    fun `R-DESKTOP-22 the fields are in the order a card is read when it is edited`() {
        val top = listOf("Number", "Expiry", "Security code (CVC)", "Cardholder").map { screen.boundsOf(it) }
        assertEquals(top, top.sortedWith(compareBy({ it.top }, { it.left })))
    }

    @Test
    fun `R-DESKTOP-21 the date is read when an older entry has spaces round its slash`() {
        assertEquals("0128", expiryStored("1 / 28"))
        assertEquals("1228", expiryStored("12 / 2028"))
    }

    @Test
    fun `R-DESKTOP-21 an older entry is saved with the date it has when only its title is changed`() {
        for (date in listOf("2028-12", "13/2028", "00/28")) {
            assertEquals(date, savedAgain(ItemPayload.Card("Visa", cardExpiry = date)).cardExpiry)
        }
    }

    @Test
    fun `R-DESKTOP-22 a copied card number has no spaces when it is drawn in groups`() {
        val visa = VaultItem(ItemId.random(), createdAt = 0, updatedAt = 0, ItemPayload.Card("Visa", cardNumber = SecretText.of("4111 1111 1111 1111")))
        val board = Clipboard("test")
        val vault = Fixtures.openVault(listOf(visa), Fixtures.holder(clipboard = Fixtures.clipboard(board)))
        PressedScreen(Width, Height) {
            ItemDetailPane(vault.entries, visa, {}, {}, onBack = null, onDeleted = {})
        }.use { it.click("Copy number") }
        assertEquals("4111111111111111", board.getData(DataFlavor.stringFlavor))
    }

    @Test
    fun `R-DESKTOP-22 a number that is not only digits is kept when only its title is changed`() {
        for (number in listOf("GIFT-AB12-3456", "1".repeat(CardNumber.MAX_DIGITS + 3))) {
            assertEquals(number, savedAgain(ItemPayload.Card("Gift", cardNumber = SecretText.of(number))).cardNumber.reveal { it })
        }
    }

    /** What [card] holds after its title was changed in the editor and nothing else. */
    private fun savedAgain(card: ItemPayload.Card): ItemPayload.Card {
        val old = VaultItem(ItemId.random(), createdAt = 0, updatedAt = 0, card)
        val fields = EditableFields(old)
        var again: VaultItem? = null
        PressedScreen(Width, Height) { EditItemPane(Fixtures.openVault(listOf(old)).entries, fields, onCancel = {}, onSaved = { again = it }) }.use {
            it.focus("Title")
            it.type("2")
            it.click("Save")
        }
        return checkNotNull(again) { "it was not saved" }.payload as ItemPayload.Card
    }

    /** [typed] a key at a time, what the field then [shows], and what the entry [stores]. */
    private fun expiry(typed: String, shows: String, stores: String) {
        screen.focus("Expiry")
        screen.type(typed)
        assertEquals(shows, screen.textIn("Expiry"))
        screen.click("Save")
        assertEquals(stores, card?.cardExpiry)
    }

    private companion object {
        const val Width = 720
        const val Height = 900
        const val WrongMonth = "The month is 01 to 12."
        const val NotWhole = "Month and year, like 12/28."
    }
}
