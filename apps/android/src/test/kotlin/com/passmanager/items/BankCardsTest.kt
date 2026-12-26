package com.passmanager.items

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.passmanager.app.Route
import com.passmanager.app.create
import com.passmanager.app.items
import com.passmanager.app.save
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.items.attachments.AttachmentDraft
import com.passmanager.robots.buttonNamed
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

/** How a card comes to a bank and goes from one to another, from each of the three screens that say so. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BankCardsTest {

    @get:Rule
    val rule = createComposeRule()

    private val app by lazy { AppHost(rule) }
    private val bonus = card("Bonus", "4111111111111111")
    private val axess = card("Axess", "5555555555554444")
    private val garanti = bank("Garanti BBVA", bonus)
    private val akbank = bank("Akbank", axess)

    private fun card(title: String, number: String) =
        VaultItem(ItemId.random(), 1, 1, ItemPayload.Card(title, cardNumber = SecretText.of(number), cardExpiry = "1229"))

    private fun bank(title: String, vararg cards: VaultItem) =
        VaultItem(ItemId.random(), 1, 1, ItemPayload.Bank(title, accountNumber = SecretText.of("12345"), cardIds = cards.map { it.id }))

    private fun open(route: Route, vararg entries: VaultItem) {
        app.launch()
        app.model.create("correct horse battery staple")
        entries.forEach(app.model::save)
        app.model.open(route)
        rule.waitForIdle()
    }

    private fun page(item: VaultItem) = Route.Entry(item.id.value)

    private fun form(item: VaultItem) = Route.Editor(item.id.value)

    private fun press(button: String) {
        rule.onNode(buttonNamed(button)).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun saveForm() {
        rule.onNode(buttonNamed("Save entry")).performClick()
        rule.waitForIdle()
    }

    private fun entry(item: VaultItem) = app.model.items.single { it.id == item.id }

    private fun cardsOf(bank: VaultItem) = (entry(bank).payload as ItemPayload.Bank).cardIds

    @Test
    fun `R-BANK-06 a card already in the vault is linked from the bank's page, and moves there from another bank`() {
        val spare = card("Spare", "4012888888881881")
        open(page(garanti), bonus, axess, spare, garanti, akbank)
        press("Add a card")
        rule.onNode(hasText("Now with Akbank")).assertExists()
        press("Axess")
        assertEquals(listOf(bonus.id, axess.id), cardsOf(garanti))
        assertEquals(emptyList(), cardsOf(akbank))
        for (bank in listOf(garanti, akbank)) assertTrue(entry(bank).updatedAt > 1, "an import of an older backup would undo the move")

        press("Add a card")
        rule.onNode(buttonNamed("Axess")).assertDoesNotExist()
        press("Spare")
        assertEquals(listOf(bonus.id, axess.id, spare.id), cardsOf(garanti))
    }

    @Test
    fun `R-BANK-06 a bank with no other card to offer goes straight to a new one`() {
        open(page(garanti), bonus, garanti)
        press("Add a card")
        assertEquals(Route.Editor(null, ItemCategory.CARD, garanti.id.value), app.model.route)
    }

    @Test
    fun `R-BANK-06 a new card is one of the choices`() {
        open(page(garanti), bonus, axess, garanti)
        press("Add a card")
        press("New card")
        assertEquals(Route.Editor(null, ItemCategory.CARD, garanti.id.value), app.model.route)
        app.model.back()
        rule.waitForIdle()
        rule.onNode(buttonNamed("New card")).assertDoesNotExist()
    }

    @Test
    fun `R-BANK-07 a card no bank lists is given its bank on its own page`() {
        open(page(bonus), bonus, bank("Akbank"))
        press("Choose the bank")
        press("Akbank")
        val akbank = app.model.items.single { it.payload is ItemPayload.Bank }
        assertEquals(listOf(bonus.id), cardsOf(akbank))
        rule.onNode(buttonNamed("Choose the bank")).assertDoesNotExist()
        rule.onNode(buttonNamed("Akbank")).assertExists()
    }

    @Test
    fun `R-BANK-07 a card's page asks for no bank when the vault has none`() {
        open(page(bonus), bonus)
        rule.onNode(buttonNamed("Choose the bank")).assertDoesNotExist()
    }

    @Test
    fun `R-BANK-08 the form shows only the bank's own cards, and one picked in it moves when it is saved`() {
        open(form(garanti), bonus, axess, garanti, akbank)
        rule.onNode(hasText("Bonus")).assertExists()
        rule.onNode(hasText("Axess")).assertDoesNotExist()
        press("Add a card")
        press("Axess")
        rule.onNode(hasContentDescription("Unlink Axess")).assertExists()
        rule.onNode(buttonNamed("Add a card")).assertDoesNotExist()
        assertEquals(listOf(axess.id), cardsOf(akbank))
        saveForm()
        assertEquals(listOf(bonus.id, axess.id), cardsOf(garanti))
        assertEquals(emptyList(), cardsOf(akbank))
    }

    @Test
    fun `R-BANK-08 a card two banks list is taken from neither when one of them is edited`() {
        val joint = bank("Joint account", bonus)
        open(form(garanti), bonus, garanti, joint)
        app.edit.title("Garanti")
        saveForm()
        assertEquals(listOf(bonus.id), cardsOf(garanti))
        assertEquals(listOf(bonus.id), cardsOf(joint))
    }

    @Test
    fun `R-BANK-08 a bank left open in the form does not take back a card that has moved`() {
        open(form(akbank), bonus, axess, garanti, akbank)
        app.edit.title("Akbank 2")
        app.model.open(page(garanti))
        rule.waitForIdle()
        press("Add a card")
        press("Axess")
        app.model.back()
        rule.waitForIdle()
        saveForm()
        assertEquals("Akbank 2", entry(akbank).payload.title)
        assertEquals(emptyList(), cardsOf(akbank))
        assertEquals(listOf(bonus.id, axess.id), cardsOf(garanti))
    }

    @Test
    fun `R-BANK-08 a card unlinked and picked again in the form is taken from the other bank that lists it`() {
        val joint = bank("Joint account", bonus)
        open(form(garanti), bonus, garanti, joint)
        press("Unlink Bonus")
        press("Add a card")
        press("Bonus")
        saveForm()
        assertEquals(listOf(bonus.id), cardsOf(garanti))
        assertEquals(emptyList(), cardsOf(joint))
    }

    @Test
    fun `R-BANK-08 a new bank takes the card picked for it`() {
        open(Route.Editor(null, ItemCategory.BANK), axess, akbank)
        app.edit.title("Garanti BBVA")
        app.edit.account("12345")
        press("Add a card")
        press("Axess")
        saveForm()
        val made = app.model.items.single { it.payload.title == "Garanti BBVA" }
        assertEquals(listOf(axess.id), cardsOf(made))
        assertEquals(emptyList(), cardsOf(akbank))
    }

    @Test
    fun `R-BANK-08 a bank that no longer lists a card, but is open in the form with it, takes it from no one`() {
        open(form(akbank), bonus, axess, garanti, akbank)
        app.edit.title("Akbank 2")
        // As an import does, which tells no open form.
        app.model.save(akbank.edited((akbank.payload as ItemPayload.Bank).copy(cardIds = emptyList()), now = 2))
        app.model.save(garanti.edited((garanti.payload as ItemPayload.Bank).copy(cardIds = listOf(bonus.id, axess.id)), now = 2))
        rule.waitForIdle()
        saveForm()
        assertEquals(listOf(bonus.id, axess.id), cardsOf(garanti))
    }

    @Test
    fun `R-BANK-08 a card picked for a bank that became a login before it was saved stays where it was`() {
        open(Route.Editor(null, null), axess, akbank)
        app.edit.kind("Bank")
        press("Add a card")
        press("Axess")
        app.edit.kind("Login")
        app.edit.title("GitHub")
        app.edit.password("hunter2")
        saveForm()
        assertTrue(app.model.items.any { it.payload.title == "GitHub" })
        assertEquals(listOf(axess.id), cardsOf(akbank))
    }

    @Test
    fun `R-BANK-08 a card picked twice and then unlinked is not taken`() {
        val fields = EditableFields(garanti, "")
        repeat(2) { fields.pick(axess.id) }
        fields.unlink(axess.id)
        assertEquals(emptyList(), fields.pickedCards.toList())
    }

    @Test
    fun `R-BANK-06 a card that could not be linked is said where the owner is looking`() {
        val many = List(12) { card("Card $it", "4111111111111111") }
        val full = bank("Garanti BBVA", *many.toTypedArray())
        open(page(full), *many.toTypedArray(), axess, full)
        val files = RuntimeEnvironment.getApplication().filesDir
        files.setWritable(false)
        try {
            // Twice: the same sentence again is a new answer.
            repeat(2) {
                press("Add a card")
                press("Axess")
                rule.onNode(hasText(requireNotNull(app.model.itemsModel.failureMessage))).assertIsDisplayed()
            }
        } finally {
            files.setWritable(true)
        }
        assertEquals(many.map { it.id }, cardsOf(full))
    }

    @Test
    fun `R-BANK-06 a card two banks list names both`() {
        val joint = bank("Joint account", axess)
        open(page(garanti), bonus, axess, garanti, akbank, joint)
        press("Add a card")
        rule.onNode(hasText("Now with Akbank, Joint account")).assertExists()
    }

    @Test
    fun `R-BANK-08 a card just unlinked in the form is not said to be with that bank`() {
        open(form(garanti), bonus, garanti)
        press("Unlink Bonus")
        press("Add a card")
        rule.onNode(buttonNamed("Bonus")).assertExists()
        rule.onNode(hasText("Now with", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `R-BANK-06 a new card whose file failed is not taken back from the bank it was moved to`() {
        open(page(garanti), garanti, akbank)
        val model = app.model.itemsModel
        repeat(2) { attempt ->
            model.saveFromEditor(axess, forBank = garanti.id.value, AttachmentDraft(), onSaved = {})
            rule.waitForIdle()
            if (attempt == 0) model.linkCard(axess.id, akbank.id)
            rule.waitForIdle()
        }
        assertEquals(listOf(axess.id), cardsOf(akbank))
        assertEquals(listOf(bonus.id), cardsOf(garanti))
    }
}
