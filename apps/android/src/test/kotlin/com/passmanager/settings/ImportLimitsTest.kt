package com.passmanager.settings

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import com.passmanager.app.AppModel
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.flows.resetAppStorage
import com.passmanager.tools.ScreenRenderer
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What an import file from someone else may cost the phone (ADR-0010 §4, §5): memory, by its
 * size, and time, by the key derivation it asks for.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class ImportLimitsTest {

    /** Zeros, made as they are read, so a test can count how much of the file was taken. */
    private class CountingStream(private val length: Long) : InputStream() {
        var delivered = 0L
            private set

        override fun read(): Int {
            if (delivered >= length) return -1
            delivered++
            return 0
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (delivered >= length) return -1
            val n = minOf(len.toLong(), length - delivered).toInt()
            b.fill(0, off, off + n)
            delivered += n
            return n
        }
    }

    /** Declares a gibibyte, the way a document provider answers the size question. */
    class GibibyteProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                addRow(arrayOf<Any>("backup.pmvault", 1L shl 30))
            }
        override fun getType(uri: Uri): String = "application/octet-stream"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private val application = RuntimeEnvironment.getApplication()

    private fun openVault(maxImportBytes: Int = Limit): AppModel {
        resetAppStorage(application)
        val model = AppModel(application, Dispatchers.Unconfined, createCost = Cheap, maxImportBytes = maxImportBytes)
        model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        return model
    }

    @Test
    fun `R-IMPORT-02 an import whose declared size is over the limit is refused without reading it`() {
        val model = openVault()
        Robolectric.setupContentProvider(GibibyteProvider::class.java, "gibibyte.files")
        val uri = Uri.parse("content://gibibyte.files/backup")
        val stream = CountingStream(10)
        shadowOf(application.contentResolver).registerInputStream(uri, stream)

        model.settingsModel.pickImport(uri)

        assertEquals(0L, stream.delivered)
        assertEquals("This file is larger than the 64\u00A0KB a backup may be.", model.failure)
        assertFalse(model.settingsModel.asksImportPassphrase)
    }

    @Test
    fun `R-IMPORT-02 an import that does not say its size is read at most one byte past the limit`() {
        val model = openVault()
        val uri = Uri.parse("content://unsized.files/backup")
        val stream = CountingStream(Limit * 100L)
        shadowOf(application.contentResolver).registerInputStream(uri, stream)

        model.settingsModel.pickImport(uri)

        assertTrue(stream.delivered <= Limit + 1L, "read ${stream.delivered} bytes")
        assertNotNull(model.failure)
        assertFalse(model.settingsModel.asksImportPassphrase)
    }

    @Test
    fun `R-IMPORT-03 a costlier file asks first, and opens only after the owner agrees`() {
        val file = costlyExport(FilePassphrase)
        val model = openVault(maxImportBytes = 1024 * 1024)
        val uri = Uri.parse("content://costly.files/backup")
        shadowOf(application.contentResolver).registerInputStream(uri, ByteArrayInputStream(file))

        model.settingsModel.pickImport(uri)
        model.settingsModel.readImport(FilePassphrase)
        assertEquals(MorePasses, model.settingsModel.importCost)
        assertNull(model.settingsModel.importPreview, "nothing is derived before the answer")

        model.settingsModel.agreeToImportCost()
        assertNull(model.settingsModel.importCost)
        assertNotNull(model.settingsModel.importPreview, model.failure)
        model.settingsModel.applyImport {}
        assertEquals(listOf("Bank"), model.items.map { it.payload.title })
    }

    @Test
    fun `R-IMPORT-03 refusing the cost derives nothing and locking forgets the question`() {
        val file = costlyExport(FilePassphrase)
        val model = openVault(maxImportBytes = 1024 * 1024)
        val uri = Uri.parse("content://costly.files/backup")
        shadowOf(application.contentResolver).registerInputStream(uri, ByteArrayInputStream(file))

        model.settingsModel.pickImport(uri)
        model.settingsModel.readImport(FilePassphrase)
        model.settingsModel.refuseImportCost()
        assertNull(model.settingsModel.importCost)
        assertNull(model.settingsModel.importPreview)

        shadowOf(application.contentResolver).registerInputStream(uri, ByteArrayInputStream(file))
        model.settingsModel.pickImport(uri)
        model.settingsModel.readImport(FilePassphrase)
        assertNotNull(model.settingsModel.importCost)
        model.lock()
        assertNull(model.settingsModel.importCost)
    }

    private companion object {
        /** Small enough that a test reads past it in an instant. */
        const val Limit = 64 * 1024
        const val FilePassphrase = "the passphrase set on export"
        val Cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)
    }
}
