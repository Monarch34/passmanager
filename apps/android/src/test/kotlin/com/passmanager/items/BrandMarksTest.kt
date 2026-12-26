package com.passmanager.items

import androidx.compose.ui.graphics.Color
import com.passmanager.app.AppModel
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.save
import com.passmanager.design.CardFaces
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.tools.ScreenRenderer
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The phone's logos, through the real model and the bundle the APK carries: the matching
 * itself is proven in core/design, what is proven here is which field of an entry the phone
 * offers it and what a lock leaves behind.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class BrandMarksTest {

    /** Immediate dispatchers: the unlock and the matching are done before the next line. */
    private fun open(payload: ItemPayload): Pair<AppModel, ItemId> {
        val model = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)
        model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        val id = ItemId.random()
        model.save(VaultItem(id, createdAt = 1, updatedAt = 1, payload = payload))
        return model to id
    }

    private val github = ItemPayload.Login("Work", address = "https://github.com/login", password = SecretText.of("hunter2"))

    @Test
    fun `R-ICON-07 phone finds a logo in the bundle it ships when a login's address names a brand`() {
        val (model, id) = open(github)
        assertNotNull(model.itemsModel.brands.of(id))
    }

    @Test
    fun `R-ICON-08 phone holds no logo when the vault locks`() {
        val (model, id) = open(github)
        fun network() = model.itemsModel.brands.look(0, "4111111111111111", bank = null).networkMark
        assertNotNull(model.itemsModel.brands.of(id), "the entry had a logo while the vault was open")
        assertNotNull(network())
        model.lock()
        assertNull(model.itemsModel.brands.of(id))
        assertNull(network())
    }

    private fun card(title: String) =
        ItemPayload.Card(title, cardNumber = SecretText.of("4111111111111111"), cardExpiry = "1229")

    private fun AppModel.faceOf(id: ItemId) = itemsModel.brands.look(0, "4", itemsModel.brands.of(id)).face

    @Test
    fun `R-CARD-06 a card wears the colour of the bank it is listed in, whatever it is called`() {
        val (model, id) = open(card("Garanti BBVA"))
        val byName = model.faceOf(id)
        model.save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Bank("Salary", bankName = "Akbank", cardIds = listOf(id))))

        val red = assertNotNull(model.itemsModel.brands.bankNamed("Akbank"))
        assertEquals(Color(CardFaces.ofBank(red.own)), model.faceOf(id))
        assertNotEquals(byName, model.faceOf(id))
    }

    @Test
    fun `R-CARD-06 a card in no bank's list is known by its name, and a network's name is no bank`() {
        val (model, named) = open(card("Akbank"))
        assertNotEquals(Color(CardFaces.TEAL), model.faceOf(named))
        for (network in listOf("Visa", "MasterCard")) {
            val id = ItemId.random()
            model.save(VaultItem(id, 1, 1, card(network)))
            assertEquals(Color(CardFaces.TEAL), model.faceOf(id), network)
            assertNull(model.itemsModel.brands.bankNamed(network))
        }
    }

    @Test
    fun `R-CARD-06 a bank entry named after a network gives its cards no bank`() {
        val (model, id) = open(card("Akbank"))
        val byName = model.faceOf(id)
        model.save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Bank("Visa", cardIds = listOf(id))))
        assertEquals(byName, model.faceOf(id))
    }

    @Test
    fun `R-CARD-09 a card carries its network's mark once when the network is its bank too`() {
        val (model, id) = open(card("Amex"))
        val look = model.itemsModel.brands.look(0, "378282246310005", model.itemsModel.brands.of(id))
        assertNotNull(look.networkMark)
        assertNull(look.emblem)
        assertNotEquals(Color(CardFaces.TEAL), look.face)
    }

    @Test
    fun `R-ICON-05 phone matches a bank by its bank name when the bank has one`() {
        val (model, id) = open(ItemPayload.Bank("Salary account", bankName = "HSBC"))
        assertNotNull(model.itemsModel.brands.of(id))
    }

    @Test
    fun `R-ICON-05 phone does not read an identity's postal address as a web address`() {
        val (model, id) = open(ItemPayload.Identity("Home", address = "github.com"))
        assertNull(model.itemsModel.brands.of(id))
    }

    @Test
    fun `R-ICON-10 phone gives a brand without a logo its colour and nothing to draw`() {
        val (model, id) = open(ItemPayload.Bank("Salary account", bankName = "Akbank"))
        val mark = assertNotNull(model.itemsModel.brands.of(id))
        assertNull(mark.vector)
    }
}
