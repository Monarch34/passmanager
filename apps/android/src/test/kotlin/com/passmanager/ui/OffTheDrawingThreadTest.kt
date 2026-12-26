package com.passmanager.ui

import android.net.Uri
import com.passmanager.app.AppModel
import com.passmanager.app.attachBytes
import com.passmanager.app.attachments
import com.passmanager.app.create
import com.passmanager.app.delete
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.query
import com.passmanager.app.save
import com.passmanager.app.unlock
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The model hands vault work to its worker and comes back at once. The worker here runs
 * nothing until the test says so: that is what a slow phone looks like from the drawing thread.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class OffTheDrawingThreadTest {

    private val worker = HeldWorker()

    private fun openVault(): AppModel {
        val application = RuntimeEnvironment.getApplication()
        resetAppStorage(application)
        val model = AppModel(application, worker, createCost = FloorCost)
        model.create("correct horse battery staple")
        worker.runAll()
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        return model
    }

    private fun note(title: String) = VaultItem(
        id = ItemId.random(),
        createdAt = 1,
        updatedAt = 1,
        payload = ItemPayload.Note(title, notes = SecretText.of("")),
    )

    @Test
    fun `R-FLOW-06 save returns at once and the entry appears when the worker has run`() {
        val model = openVault()

        model.save(note("Wi-Fi"))

        assertTrue(model.items.isEmpty(), "the save ran on the drawing thread")
        worker.runAll()
        assertEquals(listOf("Wi-Fi"), model.items.map { it.payload.title })
    }

    @Test
    fun `R-FLOW-06 delete returns at once and the entry goes when the worker has run`() {
        val model = openVault()
        val wifi = note("Wi-Fi")
        model.save(wifi)
        worker.runAll()

        model.delete(wifi.id)

        assertEquals(listOf("Wi-Fi"), model.items.map { it.payload.title }, "the delete ran on the drawing thread")
        worker.runAll()
        assertTrue(model.items.isEmpty())
    }

    @Test
    fun `R-FLOW-06 an entry's attachments are listed when the worker has run`() {
        val model = openVault()
        val wifi = note("Wi-Fi")
        model.save(wifi)
        worker.runAll()
        model.attachBytes(wifi, "router.txt", "text/plain", "admin".encodeToByteArray())

        var shown: List<String>? = null
        model.attachments(wifi) { list -> shown = list.map { it.filename } }

        assertEquals(null, shown, "the listing ran on the drawing thread")
        worker.runAll()
        assertEquals(listOf("router.txt"), shown)
    }

    @Test
    fun `R-FLOW-06 a search returns at once and narrows the list when the worker has run`() {
        val model = openVault()
        model.save(note("Wi-Fi"))
        worker.runAll()

        model.query = "nothing like it"

        assertEquals(1, model.itemsModel.search.visible.size, "the search ran on the drawing thread")
        worker.runAll()
        assertTrue(model.itemsModel.search.visible.isEmpty())
    }

    @Test
    fun `R-FLOW-06 the last search wins when an older one ends after it`() {
        val model = openVault()
        model.save(note("Wi-Fi"))
        worker.runAll()

        model.query = "nothing like it"
        model.query = "Wi-Fi"
        worker.work(newestFirst = true)
        worker.runAll()

        assertEquals(1, model.itemsModel.search.visible.size)
    }

    @Test
    fun `R-FLOW-06 a backup is written where the owner chose when the worker has run`() {
        val application = RuntimeEnvironment.getApplication()
        val backup = Uri.parse("content://backups.example/passmanager.pmvault")
        val file = ByteArrayOutputStream()
        shadowOf(application.contentResolver).registerOutputStream(backup, file)
        val model = openVault()
        model.settingsModel.export("the passphrase set on this export")
        worker.runAll()

        model.settingsModel.writeExport(backup) {}

        assertEquals(0, file.size(), "the backup was written on the drawing thread")
        worker.runAll()
        assertTrue(file.size() > 0)
    }

    @Test
    fun `R-FLOW-06 settings are at work until a backup is written`() {
        val application = RuntimeEnvironment.getApplication()
        val backup = Uri.parse("content://backups.example/passmanager.pmvault")
        shadowOf(application.contentResolver).registerOutputStream(backup, ByteArrayOutputStream())
        val settings = openVault().settingsModel
        settings.export("the passphrase set on this export")
        worker.runAll()

        settings.writeExport(backup) {}

        assertTrue(settings.busy)
        worker.runAll()
        assertFalse(settings.busy)
    }

    /** A new vault, asked to read a backup of another one that holds "Wi-Fi"; the worker has not run. */
    private fun readingABackup(): AppModel {
        val application = RuntimeEnvironment.getApplication()
        val backup = Uri.parse("content://backups.example/passmanager.pmvault")
        val file = ByteArrayOutputStream()
        shadowOf(application.contentResolver).registerOutputStream(backup, file)
        openVault().apply {
            save(note("Wi-Fi"))
            worker.runAll()
            settingsModel.export("the passphrase set on this export")
            worker.runAll()
            settingsModel.writeExport(backup) {}
            worker.runAll()
        }
        val model = openVault()
        shadowOf(application.contentResolver).registerInputStream(backup, ByteArrayInputStream(file.toByteArray()))
        model.settingsModel.pickImport(backup)
        worker.runAll()
        model.settingsModel.readImport("the passphrase set on this export")
        return model
    }

    @Test
    fun `R-IMPORT-07 a backup being read is let go of when the vault is locked meanwhile`() {
        val model = readingABackup()
        worker.runWithoutDrawing()

        model.lock()
        worker.runAll()

        assertNull(model.settingsModel.importPreview, "the backup's key was kept past the lock")
    }

    @Test
    fun `R-FLOW-06 import returns at once and the entries appear when the worker has run`() {
        val model = readingABackup()
        worker.runAll()

        model.settingsModel.applyImport {}

        assertTrue(model.items.isEmpty(), "the import ran on the drawing thread")
        worker.runAll()
        assertEquals(listOf("Wi-Fi"), model.items.map { it.payload.title }, model.failure)
    }

    @Test
    fun `R-FLOW-06 unlock sweeps a deleted entry's attachment when only the worker has run`() {
        val model = openVault()
        val wifi = note("Wi-Fi")
        model.save(wifi)
        worker.runAll()
        model.attachBytes(wifi, "router.txt", "text/plain", "admin".encodeToByteArray())
        val attachment = File(RuntimeEnvironment.getApplication().filesDir, "blobs").listFiles()!!.single()
        val sealed = attachment.readBytes()
        model.delete(wifi.id)
        worker.runAll()
        attachment.writeBytes(sealed)
        model.lock()

        model.unlock("correct horse battery staple")
        worker.runWithoutDrawing()

        assertFalse(attachment.exists(), "the sweep was left to the drawing thread")
    }

    private companion object {
        val FloorCost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
    }
}
