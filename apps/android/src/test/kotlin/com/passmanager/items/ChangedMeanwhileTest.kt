package com.passmanager.items

import android.Manifest
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.passmanager.app.AppModel
import com.passmanager.app.MainActivity
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.save
import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.AndroidBlobFileStore
import com.passmanager.data.vaultFiles
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.items.attachments.PendingAttachment
import com.passmanager.tools.ScreenRenderer
import com.passmanager.vault.Attachment
import com.passmanager.vault.UnlockResult
import com.passmanager.vault.Vault
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The browser beside the open application saves through the fill screen, which opens the vault by itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class ChangedMeanwhileTest {

    private val application = RuntimeEnvironment.getApplication()
    private val github = login("GitHub", "old")
    private val model: AppModel

    init {
        resetAppStorage(application)
        model = AppModel(application, Dispatchers.Unconfined, createCost = FloorCost)
        model.create(Passphrase)
        model.save(github)
    }

    private fun login(title: String, password: String) =
        VaultItem(ItemId.random(), 1, 1, ItemPayload.Login(title, password = SecretText.of(password)))

    private fun VaultItem.withPassword(password: String) =
        edited((payload as ItemPayload.Login).copy(password = SecretText.of(password)), now = 2)

    private fun saveBeside(item: VaultItem) {
        val opened = Secret.ofUtf8(Passphrase).use { Vault.unlock(vaultFiles(application), AndroidBlobFileStore(application), it) }
        assertIs<UnlockResult.Unlocked>(opened).session.apply { save(item) }.lock()
    }

    private fun edit(item: VaultItem): EditorDraft =
        model.itemsModel.editors.draft(EditorKey(item.id.value, null, null, "")) {
            EditorDraft(model.itemsModel.item(item.id.value), null, "")
        }

    /** What the editor's Save does. */
    private fun save(editor: EditorDraft, item: VaultItem): Boolean {
        var saved = false
        model.itemsModel.saveFromEditor(
            editor.fields.toItem(editor.category, model.itemsModel.toEdit(item.id.value), editor.newId),
            forBank = null,
            draft = editor.attachments,
            picked = editor.fields.pickedCards,
            from = editor.from,
        ) { saved = true }
        return saved
    }

    private fun passwordKept() =
        (model.items.single { it.id == github.id }.payload as ItemPayload.Login).password.reveal { it }

    @Test
    fun `R-FLOW-42 an editor open since before does not write an older password back`() {
        val editor = edit(github)
        editor.fields.username = "ada"
        saveBeside(github.withPassword("new"))

        assertFalse(save(editor, github))
        assertEquals(
            "This entry was changed while you were editing it, so nothing was saved. " +
                "Copy what you typed, close this page, then open the entry again.",
            model.failure,
        )
        assertEquals("new", passwordKept())
        assertEquals("ada", editor.fields.username)
    }

    @Test
    fun `R-FLOW-42 nor does it once the list has shown the change`() {
        val editor = edit(github)
        editor.fields.username = "ada"
        saveBeside(github.withPassword("new"))
        model.returned()
        assertEquals("new", passwordKept())

        assertFalse(save(editor, github))
        assertEquals("new", passwordKept())
    }

    @Test
    fun `R-FLOW-42 a change to another entry stops no save`() {
        val editor = edit(github)
        editor.fields.username = "ada"
        saveBeside(login("Spotify", "other"))

        assertTrue(save(editor, github), model.failure)
        assertEquals(2, model.items.size)
    }

    @Test
    fun `R-FLOW-42 a card this application linked stops no save of its banks`() {
        val axess = VaultItem(ItemId.random(), 1, 1, ItemPayload.Card("Axess", cardNumber = SecretText.of("5555555555554444")))
        fun bank(title: String, vararg cards: ItemId) =
            VaultItem(ItemId.random(), 1, 1, ItemPayload.Bank(title, accountNumber = SecretText.of("1"), cardIds = cards.toList()))
        val garanti = bank("Garanti BBVA")
        val akbank = bank("Akbank", axess.id)
        listOf(axess, garanti, akbank).forEach(model::save)
        val editors = listOf(garanti, akbank).associateWith(::edit)
        model.itemsModel.linkCard(axess.id, garanti.id)

        for ((bank, editor) in editors) {
            editor.fields.notes = "changed"
            assertTrue(save(editor, bank), model.failure)
        }
        fun cardsOf(bank: VaultItem) = (model.itemsModel.item(bank.id.value)?.payload as ItemPayload.Bank).cardIds
        assertEquals(listOf(axess.id), cardsOf(garanti))
        assertEquals(emptyList(), cardsOf(akbank))
    }

    @Test
    fun `R-FLOW-42 an entry Save brings back is newer than its deletion`() {
        val editor = edit(github)
        val deletedAt = System.currentTimeMillis()
        model.itemsModel.delete(github.id)

        assertTrue(save(editor, github), model.failure)

        assertTrue(model.items.single().updatedAt >= deletedAt, "the next restore would delete it again")
    }

    @Test
    fun `R-FLOW-42 an entry Save brings back has the file an earlier try had sealed`() {
        val editor = edit(github)
        editor.pick("codes")
        assertTrue(save(editor, github), model.failure)
        model.itemsModel.delete(github.id)

        assertTrue(save(editor, github), model.failure)

        assertEquals(1, File(application.filesDir, "blobs").list()!!.size)
    }

    private fun EditorDraft.pick(content: String) {
        val bytes = content.encodeToByteArray()
        val tile = Attachment("picked-1", "codes.txt", "text/plain", bytes.size.toLong(), createdAt = 1, thumbnail = null)
        attachments.add(PendingAttachment(tile, Secret.adopt(bytes)))
    }

    @Test
    fun `R-FLOW-42 a save tried again after a file failed is not stopped by the first`() {
        val editor = edit(github)
        editor.fields.username = "ada"
        editor.pick("codes")
        val blobs = File(application.filesDir, "blobs").apply { mkdirs() }
        blobs.setWritable(false)
        try {
            assertFalse(save(editor, github))
        } finally {
            blobs.setWritable(true)
        }

        assertTrue(save(editor, github), model.failure)
        assertEquals(1, blobs.list()!!.size)
    }

    @Test
    fun `R-FLOW-43 it is there also when another change here read the vault first`() {
        val spotify = login("Spotify", "other")
        saveBeside(spotify)
        model.settingsModel.changePassphrase(Passphrase, "another passphrase, long enough") {}
        assertEquals(1, model.items.size)

        model.returned()

        assertEquals(setOf(github.id, spotify.id), model.items.map { it.id }.toSet())
    }

    @Test
    fun `R-FLOW-43 a login saved beside the application is in its list once it is touched again`() {
        // Granted at install on a phone; Robolectric grants nothing by itself.
        shadowOf(application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        val activity = Robolectric.buildActivity(MainActivity::class.java)
        // Already in the activity's store, so it finds this one.
        ViewModelProvider(activity.get(), viewModelFactory { initializer { model } })[AppModel::class.java]
        activity.setup().topActivityResumed(false)
        val spotify = login("Spotify", "other")
        saveBeside(spotify)
        assertEquals(1, model.items.size)

        activity.topActivityResumed(true)

        assertEquals(setOf(github.id, spotify.id), model.items.map { it.id }.toSet())
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        val FloorCost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
    }
}
