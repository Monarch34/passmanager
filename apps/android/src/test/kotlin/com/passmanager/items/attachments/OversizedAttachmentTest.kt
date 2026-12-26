package com.passmanager.items.attachments

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import com.passmanager.app.attach
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.save
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.PmBlob
import com.passmanager.tools.ScreenRenderer
import com.passmanager.app.AppModel
import com.passmanager.ui.listedAttachments
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class OversizedAttachmentTest {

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

    /** Answers the size question the way a document provider does. */
    class SizedProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                addRow(arrayOf<Any>("scan.pdf", TooLarge))
            }
        override fun getType(uri: Uri): String = "application/pdf"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private val application = RuntimeEnvironment.getApplication()

    private fun openVaultWithNote(): Pair<AppModel, VaultItem> {
        resetAppStorage(application)
        val model = AppModel(application, Dispatchers.Unconfined)
        model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        val note = VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Scans", notes = SecretText.of("")))
        model.save(note)
        return model to note
    }

    @Test
    fun `R-ATTACH-01 file over the limit is refused after reading at most one byte past it`() {
        val (model, note) = openVaultWithNote()
        val uri = Uri.parse("content://unsized.files/big")
        val stream = CountingStream(TooLarge)
        shadowOf(application.contentResolver).registerInputStream(uri, stream)

        model.attach(note, uri)

        assertNotNull(model.failure)
        assertTrue(stream.delivered <= PmBlob.MaxContentSize + 1L, "read ${stream.delivered} bytes")
        assertTrue(model.listedAttachments(note).isEmpty())
    }

    @Test
    fun `R-ATTACH-01 file whose declared size is over the limit is refused without reading it`() {
        val (model, note) = openVaultWithNote()
        Robolectric.setupContentProvider(SizedProvider::class.java, "sized.files")
        val uri = Uri.parse("content://sized.files/big")
        val stream = CountingStream(TooLarge)
        shadowOf(application.contentResolver).registerInputStream(uri, stream)

        model.attach(note, uri)

        assertNotNull(model.failure)
        assertEquals(0L, stream.delivered)
        assertTrue(model.listedAttachments(note).isEmpty())
    }

    private companion object {
        const val TooLarge = PmBlob.MaxContentSize + 1_000_000L
    }
}
