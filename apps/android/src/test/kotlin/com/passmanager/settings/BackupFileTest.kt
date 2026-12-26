package com.passmanager.settings

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.passmanager.app.AppModel
import com.passmanager.app.Route
import com.passmanager.app.attachBytes
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.save
import com.passmanager.app.unlock
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.settings.transfer.restoresUnderWay
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.readSymbolicLink
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** The file a backup is written to and restored from, and the one it is in between. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class BackupFileTest {

    /** One document, opened as asked for: like the platform's own, it is cut short only when told to. */
    class OneDocument : ContentProvider() {
        override fun onCreate() = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            if (mode in refusedModes) throw FileNotFoundException(mode)
            else ParcelFileDescriptor.open(document, ParcelFileDescriptor.parseMode(mode))
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
            if (method == "android:deleteDocument") document.delete()
            return null
        }
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                addRow(arrayOf<Any?>(document.name, document.length().takeIf { saysSize }))
            }
        override fun getType(uri: Uri): String = "application/octet-stream"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private val application = RuntimeEnvironment.getApplication()
    private val worker = HeldWorker()
    private val place = Uri.parse("content://backups.example/document/backup")

    @BeforeTest
    fun setUp() {
        document = File.createTempFile("backup", ".pmvault")
        refusedModes = emptySet()
        saysSize = true
        Robolectric.setupContentProvider(OneDocument::class.java, "backups.example")
    }

    private fun openVault(): AppModel {
        resetAppStorage(application)
        val model = AppModel(application, worker, createCost = FloorCost)
        model.create(Passphrase)
        worker.runAll()
        return model
    }

    private fun AppModel.addPassport() {
        save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Passport", notes = SecretText.of(""))))
        worker.runAll()
        attachBytes(items.single(), "scan.png", "image/png", ByteArray(100))
        worker.runAll()
    }

    private fun AppModel.backUp() {
        settingsModel.export(Passphrase)
        worker.runAll()
        settingsModel.writeExport(place) {}
        worker.runAll()
    }

    private fun AppModel.pick() {
        settingsModel.pickImport(place)
        worker.runAll()
    }

    private fun AppModel.preview() {
        pick()
        settingsModel.readImport(Passphrase)
        worker.runAll()
        assertNotNull(settingsModel.importPreview, failure)
    }

    @Test
    fun `R-EXPORT-04 a backup saved over a longer file can be restored`() {
        document.writeBytes(ByteArray(1024 * 1024))
        val model = openVault().apply { addPassport() }

        model.backUp()

        model.preview()
    }

    @Test
    fun `R-EXPORT-04 the half of a backup is deleted when the rest could not be written`() {
        val model = openVault().apply { addPassport() }
        shadowOf(application.contentResolver).registerOutputStream(place, object : OutputStream() {
            override fun write(byte: Int) = throw IOException("No space left on device")
        })

        model.backUp()

        assertEquals("The backup couldn't be saved there. Choose another place.", model.failure)
        assertFalse(document.exists())
    }

    @Test
    fun `R-EXPORT-04 the empty file made for a backup is deleted when it cannot be opened`() {
        val model = openVault().apply { addPassport() }
        refusedModes = setOf("w", "wt")

        model.backUp()

        assertNotNull(model.failure)
        assertFalse(document.exists())
    }

    @Test
    fun `R-EXPORT-04 the empty file made for a backup is deleted when the vault locked meanwhile`() {
        for (before in listOf("", "older")) {
            val model = openVault().apply { addPassport() }
            document.writeText(before)
            model.lock()
            model.settingsModel.writeExport(place) {}
            worker.runAll()

            assertEquals("The vault locked before the backup was saved. Make the backup again.", model.failure)
            assertEquals(before.isNotEmpty(), document.exists())
        }
    }

    @Test
    fun `R-EXPORT-04 an older backup is left as it was when it cannot be opened`() {
        val model = openVault().apply { addPassport() }
        document.writeText("older")
        refusedModes = setOf("wt")

        model.backUp()

        assertNotNull(model.failure)
        assertEquals("older", document.readText())
    }

    @Test
    fun `R-EXPORT-04 a backup is saved to a new file where files cannot be cut short`() {
        val model = openVault().apply { addPassport() }
        refusedModes = setOf("wt")

        model.backUp()

        model.preview()
    }

    @Test
    fun `R-EXPORT-04 a file whose size is not said is looked into to see whether it is new`() {
        val model = openVault().apply { addPassport() }
        saysSize = false
        refusedModes = setOf("wt")

        model.backUp()

        model.preview()
        document.writeText("older")
        model.backUp()
        assertEquals("older", document.readText())
    }

    @Test
    fun `R-IMPORT-10 a restore waits for one that an earlier window is still writing`() {
        openVault().apply { addPassport() }.backUp()
        val model = openVault()
        model.preview()
        restoresUnderWay.incrementAndGet()
        try {
            model.settingsModel.applyImport {}
        } finally {
            restoresUnderWay.decrementAndGet()
        }

        assertNotNull(model.failure)
        assertNotNull(model.settingsModel.importPreview)
        assertFalse(model.settingsModel.restoringBackup)
    }

    @Test
    fun `R-IMPORT-10 the opened vault says that the last restore did not get all its attachments in`() {
        openVault().apply { addPassport() }.backUp()
        val model = openVault()
        model.preview()
        val blobs = File(application.filesDir, "blobs").apply { mkdirs(); setWritable(false) }
        try {
            model.settingsModel.applyImport {}
            worker.runAll()
        } finally {
            blobs.setWritable(true)
        }
        model.lock()

        model.unlock(Passphrase)
        worker.runAll()

        assertEquals(1, model.items.size)
        assertNotNull(model.failure)
    }

    @Test
    fun `R-EXPORT-02 a backup leaves no file on the phone while it waits for its place`() {
        val model = openVault().apply { addPassport() }
        val before = files()

        model.settingsModel.export(Passphrase)
        worker.runAll()

        assertNotNull(model.settingsModel.pendingExport)
        assertEquals(before, files())
    }

    @Test
    fun `R-FLOW-33 a restore is said once it is over and not when there was nothing to restore`() {
        openVault().apply { addPassport() }.backUp()
        val model = openVault()
        var said = 0
        model.preview()

        model.settingsModel.applyImport { said++ }
        assertEquals(0, said, "said before it was over")
        worker.runAll()
        assertEquals(1, said)

        model.preview()
        model.settingsModel.applyImport { said++ }
        worker.runAll()
        assertEquals(1, said)
    }

    @Test
    fun `R-FLOW-33 nothing is said to be restored while a backup that brings nothing is gone through`() {
        val model = openVault().apply { addPassport() }
        model.backUp()
        model.preview()

        model.settingsModel.applyImport {}

        assertFalse(model.settingsModel.busy)
        worker.runAll()
    }

    @Test
    fun `R-IMPORT-12 a file that is no backup is refused before its passphrase is asked for`() {
        val model = openVault()
        document.writeText("a holiday picture")

        model.pick()

        assertFalse(model.settingsModel.asksImportPassphrase)
        assertEquals("That file isn't a PassManager backup.", model.failure)
    }

    @Test
    fun `R-IMPORT-12 half a backup is refused before its passphrase is asked for`() {
        val model = openVault().apply { addPassport() }
        model.backUp()
        document.writeBytes(document.readBytes().let { it.copyOf(it.size / 2) })

        model.pick()

        assertFalse(model.settingsModel.asksImportPassphrase)
        assertEquals("This file is damaged, so it can't be restored.", model.failure)
    }

    @Test
    fun `R-FLOW-20 a backup opens after a mistyped passphrase without being picked again`() {
        openVault().apply { addPassport() }.backUp()
        val model = openVault()
        model.pick()
        document.delete()

        model.settingsModel.readImport("not the passphrase")
        worker.runAll()
        assertEquals("That passphrase doesn't open this file.", model.settingsModel.importPassphraseProblem)
        assertTrue(model.settingsModel.asksImportPassphrase)

        model.settingsModel.readImport(Passphrase)
        worker.runAll()
        assertNotNull(model.settingsModel.importPreview, model.failure)
        assertFalse(model.settingsModel.asksImportPassphrase)
    }

    @Test
    fun `R-IMPORT-07 a picked backup is let go of when the phone is locked before its passphrase is typed`() {
        openVault().apply { addPassport() }.backUp()
        val model = openVault()
        val before = copiesHeldOpen()
        model.pick()

        model.lock()

        assertFalse(model.settingsModel.asksImportPassphrase)
        assertEquals(before, copiesHeldOpen())
    }

    @Test
    fun `R-IMPORT-07 a file still on its way is let go of when the settings are left and nothing is said of it`() {
        openVault().apply { addPassport() }.backUp()
        val model = openVault()
        val before = copiesHeldOpen()
        for (file in listOf(document.readBytes(), ByteArray(10))) {
            document.writeBytes(file)
            model.open(Route.Settings)
            model.settingsModel.pickImport(place)
            assertTrue(model.settingsModel.busy)

            model.back()
            worker.runAll()

            assertFalse(model.settingsModel.busy || model.settingsModel.asksImportPassphrase)
            assertNull(model.failure)
            assertEquals(before, copiesHeldOpen())
        }
    }

    @Test
    fun `R-IMPORT-07 files a cloud never sends hold nothing up once they are given up`() {
        resetAppStorage(application)
        // With the worker the application has, and not a test's.
        val model = AppModel(application, createCost = FloorCost)
        fun until(happened: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (!happened()) {
                check(System.nanoTime() < deadline) { "it did not happen" }
                ShadowLooper.idleMainLooper()
                Thread.sleep(5)
            }
        }
        model.create(Passphrase)
        until { model.phase == AppModel.Phase.Unlocked }
        val sent = CountDownLatch(1)
        shadowOf(application.contentResolver).registerInputStream(place, object : InputStream() {
            override fun read(): Int = sent.await().let { -1 }
        })

        // One for each core, which is as many as there are threads for work that only computes.
        repeat(Runtime.getRuntime().availableProcessors()) {
            model.open(Route.Settings)
            model.settingsModel.pickImport(place)
            model.back()
        }
        model.save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Router", notes = SecretText.of(""))))

        try {
            until { model.items.isNotEmpty() }
        } finally {
            sent.countDown()
        }
    }

    /** A copy leaves its folder the moment it is made: only the process's open files still show it. */
    private fun copiesHeldOpen(): Int = File("/proc/self/fd").listFiles().orEmpty().count {
        runCatching { ".transfer" in it.toPath().readSymbolicLink().toString() }.getOrDefault(false)
    }

    @Test
    fun `R-IMPORT-08 the phone opens again while a backup is still being restored`() {
        openVault().apply { addPassport() }.backUp()
        val model = openVault()
        model.preview()
        model.settingsModel.applyImport {}
        model.lock()

        model.unlock(Passphrase)
        repeat(2) { worker.runNewest() }

        assertEquals(AppModel.Phase.Unlocked, model.phase)
        assertTrue(model.settingsModel.busy, "the restore was over before the phone was opened")
    }

    @Test
    fun `R-IMPORT-08 an entry is saved while a backup is still being restored`() {
        openVault().apply { addPassport() }.backUp()
        val model = openVault()
        model.preview()
        model.settingsModel.applyImport {}

        model.save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Router", notes = SecretText.of(""))))
        worker.runNewest()

        assertEquals(listOf("Router"), model.items.map { it.payload.title })
    }

    @Test
    fun `R-IMPORT-07 a backup is copied no further when the phone is locked meanwhile`() {
        val model = openVault()
        var delivered = 0
        shadowOf(application.contentResolver).registerInputStream(place, object : InputStream() {
            override fun read() = error("read in pieces")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (delivered == 0) model.lock()
                if (delivered > 10 * 1024 * 1024) return -1
                delivered += len
                return len
            }
        })

        model.pick()

        assertTrue(delivered < 1024 * 1024, "copied $delivered bytes")
    }

    @Test
    fun `R-IMPORT-10 the opened vault says that the last restore was cut off`() {
        val model = openVault()
        model.lock()
        File(application.noBackupFilesDir, "restore.unfinished").createNewFile()

        model.unlock(Passphrase)
        worker.runAll()

        assertEquals(
            "The last restore was cut off, so some attachments may be missing. Restore the same backup again to add them.",
            model.failure,
        )
        model.lock()
        model.unlock(Passphrase)
        worker.runAll()
        assertNull(model.failure)
    }

    @Test
    fun `R-IMPORT-10 a finished restore is not called cut off`() {
        openVault().apply { addPassport() }.backUp()
        val model = openVault()
        model.preview()
        model.settingsModel.applyImport {}
        worker.runAll()
        model.lock()

        model.unlock(Passphrase)
        worker.runAll()

        assertNull(model.failure)
    }

    private fun files() = application.dataDir.walk().filter { it.isFile }.map { it.path }.toSet()

    private companion object {
        lateinit var document: File
        var refusedModes = emptySet<String>()
        var saysSize = true
        const val Passphrase = "correct horse battery staple"
        val FloorCost = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)
    }
}
