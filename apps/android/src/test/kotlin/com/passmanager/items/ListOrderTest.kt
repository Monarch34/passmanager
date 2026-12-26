package com.passmanager.items

import com.passmanager.app.AppModel
import com.passmanager.app.create
import com.passmanager.app.items
import com.passmanager.app.query
import com.passmanager.app.save
import com.passmanager.app.unlock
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
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TestPassphrase = "correct horse battery staple"

/** Where an entry stands in the list, and where among what a search finds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class ListOrderTest {

    private val language = Locale.getDefault()

    @AfterTest
    fun speakAsBefore() = Locale.setDefault(language)

    private fun login(title: String, username: String = "", id: ItemId = ItemId.random()) =
        VaultItem(id, createdAt = 1, updatedAt = 1, ItemPayload.Login(title, username = username, password = SecretText.of("hunter2")))

    private fun vaultOf(vararg entries: VaultItem): AppModel {
        val model = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)
        model.create(TestPassphrase)
        entries.forEach(model::save)
        return model
    }

    private fun AppModel.shown() = itemsModel.search.visible.map { it.payload.title }

    @Test
    fun `R-FLOW-15 the list follows the Turkish alphabet when the phone speaks Turkish`() {
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        val alphabet = listOf("Cem", "Çay", "Daga", "dağ", "Dahi", "ılık", "Isı", "İzmir", "su", "Şişli", "zeytin")

        val model = vaultOf(*alphabet.reversed().map { login(it) }.toTypedArray())

        assertEquals(alphabet, model.shown())
    }

    @Test
    fun `R-FLOW-15 numbers in titles are counted and not spelled`() {
        val counted = listOf("Router", "Scan 2", "Scan 9 back", "Scan 12", "Scan 100", "Scan 1000")

        val model = vaultOf(*counted.reversed().map { login(it) }.toTypedArray())

        assertEquals(counted, model.shown())
    }

    @Test
    fun `R-FLOW-15 an entry moves to its new place when it is renamed`() {
        val id = ItemId.random()
        val model = vaultOf(login("Amazon", id = id), login("GitHub"), login("Netflix"))

        model.save(login("Zoom", id = id))

        assertEquals(listOf("GitHub", "Netflix", "Zoom"), model.shown())
    }

    @Test
    fun `R-FLOW-15 the list is in order as the vault opens`() {
        val model = vaultOf(login("Netflix"), login("Amazon"), login("GitHub"))
        model.lock()

        model.unlock(TestPassphrase)

        assertEquals(listOf("Amazon", "GitHub", "Netflix"), model.items.map { it.payload.title })
    }

    @Test
    fun `R-SEARCH-02 a title that starts with what was typed stands before one that contains it`() {
        val model = vaultOf(login("Alibaba"), login("My bank"), login("Bankomat"), login("Ata", username = "bank@example.com"))

        model.query = "BANK"

        assertEquals(listOf("Bankomat", "My bank", "Ata"), model.shown())
    }
}
