package com.passmanager.session

import android.net.Uri
import com.passmanager.app.AppModel
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.save
import com.passmanager.app.unlock
import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.AndroidBlobFileStore
import com.passmanager.data.AndroidFreshnessRecord
import com.passmanager.data.AndroidVaultFileStore
import com.passmanager.data.SecureClipboard
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.items.ItemsModel
import com.passmanager.items.attachments.AttachmentDraft
import com.passmanager.items.attachments.PendingAttachment
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import com.passmanager.vault.Attachment
import com.passmanager.vault.VaultSessionHolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The vault locked, or changed again, before something it was asked for was done. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class LockedMeanwhileTest {

    private val application = RuntimeEnvironment.getApplication()
    private val worker = HeldWorker()

    private fun openVault(): AppModel {
        resetAppStorage(application)
        val model = AppModel(application, worker, createCost = FloorCost)
        model.create(Passphrase)
        worker.runAll()
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        return model
    }

    private fun note(title: String) = VaultItem(ItemId.random(), 1, 1, ItemPayload.Note(title, notes = SecretText.of("")))

    /** Asks, and locks before the worker has begun. */
    private fun AppModel.lockedBefore(ask: AppModel.() -> Unit) {
        ask()
        lock()
        worker.runAll()
    }

    /** Asks, and locks after the worker is done and before the drawing thread has heard. */
    private fun AppModel.lockedDuring(ask: AppModel.() -> Unit) {
        ask()
        worker.runWithoutDrawing()
        lock()
        worker.runAll()
    }

    @Test
    fun `R-FLOW-26 the lock screen says an entry was not saved when the phone was locked first`() {
        val model = openVault()

        model.lockedBefore { save(note("Wi-Fi")) }

        assertEquals(NotSaved, model.failure)
    }

    @Test
    fun `R-FLOW-26 the lock screen says nothing when an entry was saved before the phone was locked`() {
        val model = openVault()

        model.lockedDuring { save(note("Wi-Fi")) }

        assertNull(model.failure)
    }

    @Test
    fun `R-FLOW-26 the lock screen says a backup was not restored when the phone was locked first`() {
        val backup = Uri.parse("content://backups.example/passmanager.pmvault")
        val file = ByteArrayOutputStream()
        shadowOf(application.contentResolver).registerOutputStream(backup, file)
        openVault().apply {
            save(note("Wi-Fi"))
            worker.runAll()
            settingsModel.export(Passphrase)
            worker.runAll()
            settingsModel.writeExport(backup) {}
            worker.runAll()
        }
        val model = openVault()
        shadowOf(application.contentResolver).registerInputStream(backup, ByteArrayInputStream(file.toByteArray()))
        model.settingsModel.pickImport(backup)
        worker.runAll()
        model.settingsModel.readImport(Passphrase)
        worker.runAll()

        model.lockedBefore { settingsModel.applyImport {} }

        assertEquals(
            "The backup couldn't be restored. Check that the phone has free storage, then try again.",
            model.failure,
        )
    }

    @Test
    fun `R-FLOW-26 the lock screen says the current passphrase was wrong when the phone was locked meanwhile`() {
        val model = openVault()

        model.lockedDuring { settingsModel.changePassphrase("not the passphrase", "another long passphrase") {} }

        assertEquals("That isn't your current passphrase.", model.failure)
    }

    @Test
    fun `R-FLOW-26 an entry saved while the passphrase is being changed does not wait for it`() {
        val model = openVault()

        model.lockedDuring {
            settingsModel.changePassphrase(Passphrase, "another long passphrase") {}
            save(note("Wi-Fi"))
        }

        assertNull(model.failure)
    }

    @Test
    fun `R-FLOW-26 a change that was not made is said when a wrong passphrase was typed meanwhile`() {
        val model = openVault()
        model.save(note("Wi-Fi"))
        model.lock()
        model.unlock("not the passphrase")
        worker.runNewest()

        worker.runAll()

        assertEquals(NotSaved, model.failure)
    }

    @Test
    fun `R-FLOW-26 a change that was not made is said when the vault was opened again meanwhile`() {
        val model = openVault()
        model.save(note("Wi-Fi"))
        model.lock()
        model.unlock(Passphrase)

        worker.runAll()

        assertEquals(NotSaved, model.failure)
    }

    @Test
    fun `R-FLOW-06 the vault opens when a file attached before the lock is still being read`() {
        val model = openVault()
        val wifi = note("Wi-Fi")
        model.save(wifi)
        worker.runAll()
        model.itemsModel.attach(wifi, Uri.parse("content://slow.example/scan.pdf"))
        model.lock()

        model.unlock(Passphrase)
        repeat(2) { worker.runNewest() }

        assertEquals(AppModel.Phase.Unlocked, model.phase)
    }

    @Test
    fun `R-FLOW-06 an entry is saved when a file attached before it is still being read`() {
        val model = openVault()
        val wifi = note("Wi-Fi")
        model.save(wifi)
        worker.runAll()
        model.itemsModel.attach(wifi, Uri.parse("content://slow.example/scan.pdf"))

        model.save(note("Router"))
        worker.runNewest()

        assertEquals(2, model.items.size)
    }

    @Test
    fun `R-FLOW-28 the phone still offers to create a vault when it was left before there was one`() {
        resetAppStorage(application)
        val model = AppModel(application, worker, createCost = FloorCost)

        model.lock()

        assertEquals(AppModel.Phase.Empty, model.phase)
    }

    @Test
    fun `R-VAULT-17 the phone asks for its passphrase when it was locked while its vault was being created`() {
        resetAppStorage(application)
        val model = AppModel(application, worker, createCost = FloorCost)

        model.lockedBefore { create(Passphrase) }

        assertEquals(AppModel.Phase.Locked, model.phase)
    }

    @Test
    fun `R-VAULT-17 a wrong passphrase is not spoken of when the phone was locked meanwhile`() {
        val model = openVault()
        model.lock()

        model.lockedDuring { unlock("not the passphrase") }

        assertNull(model.failure)
    }

    /** Asks, and ends the activity before the worker has begun. */
    private fun endedBefore(ask: VaultAccess.() -> Unit) {
        resetAppStorage(application)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessions = sessions()
        VaultAccess(sessions, LastFailure(), scope, worker, onReplaced = {}).ask()
        sessions.lock()
        scope.cancel()
        worker.work()
    }

    private fun sessions() = VaultSessionHolder(
        AndroidVaultFileStore(application),
        AndroidBlobFileStore(application),
        AndroidFreshnessRecord(application),
    )

    @Test
    fun `R-FLOW-06 a backup is written when the activity ended before the worker began`() {
        var written = false
        endedBefore { write("", work = { written = true }) {} }
        assertTrue(written)
    }

    @Test
    fun `R-VAULT-17 a key is erased when the activity ended while it was derived`() {
        var erased = false
        endedBefore { derive("", work = {}, dropped = { erased = true }) {} }
        assertTrue(erased)
    }

    @Test
    fun `R-FLOW-27 the list is the last one when two changes overlap`() {
        resetAppStorage(application)
        val main = HeldWorker()
        val scope = CoroutineScope(SupervisorJob() + main)
        val sessions = sessions()
        val access = VaultAccess(sessions, LastFailure(), scope, worker, onReplaced = {})
        val model = ItemsModel(access, application.contentResolver, SecureClipboard(application, scope), brandBundle = { "" })
        sessions.open(Secret.ofUtf8(Passphrase).use { sessions.create(it, FloorCost) }, sessions.ticket())
        val (kept, deleted) = note("Wi-Fi") to note("Router")
        fun finish() = repeat(6) {
            main.work(newestFirst = true)
            worker.work()
        }
        model.save(deleted)
        finish()

        model.save(kept)
        main.work()
        model.delete(deleted.id)
        finish()

        assertEquals(listOf(kept.id), model.items.map { it.id })
        scope.cancel()
    }

    @Test
    fun `R-FLOW-27 the list shows an entry that was saved when a file picked with it was not`() {
        val model = openVault()
        val bytes = "1111-2222".encodeToByteArray()
        val tile = Attachment("picked-1", "codes.txt", "text/plain", bytes.size.toLong(), createdAt = 1, thumbnail = null)
        val draft = AttachmentDraft().apply { add(PendingAttachment(tile, Secret.adopt(bytes))) }
        val blobs = File(application.filesDir, "blobs").apply {
            mkdirs()
            setWritable(false)
        }

        try {
            model.itemsModel.saveFromEditor(note("Wi-Fi"), forBank = null, draft, onSaved = {})
            worker.runAll()
        } finally {
            blobs.setWritable(true)
        }

        assertEquals(listOf("Wi-Fi"), model.items.map { it.payload.title })
    }

    private companion object {
        const val NotSaved = "This entry couldn't be saved. Check that the phone has free storage, then try again."
        const val Passphrase = "correct horse battery staple"
        val FloorCost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
    }
}
