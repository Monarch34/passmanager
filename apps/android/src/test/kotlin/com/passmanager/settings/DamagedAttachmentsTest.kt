package com.passmanager.settings

import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.passmanager.app.AppModel
import com.passmanager.app.attachBytes
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.save
import com.passmanager.app.unlock
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.AndroidBlobFileStore
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.components.LocalNotices
import com.passmanager.ui.components.rememberNotices
import com.passmanager.ui.listedAttachments
import com.passmanager.ui.theme.PassManagerTheme
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the owner is told about an attachment that is no longer whole, and what is left of one that never was. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class DamagedAttachmentsTest {

    @get:Rule
    val rule = createComposeRule()

    private val application = RuntimeEnvironment.getApplication()
    private val blobs get() = File(application.filesDir, "blobs")

    @Test
    fun `R-EXPORT-01 the saved backup says one attachment was left out when it is damaged`() {
        resetAppStorage(application)
        val model = AppModel(application, Dispatchers.Unconfined, createCost = Cheap)
        model.create("correct horse battery staple")
        model.save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Passport", notes = SecretText.of(""))))
        model.attachBytes(model.items.single(), "scan.png", "image/png", ByteArray(100))
        val scan = blobs.listFiles()!!.single()
        scan.writeBytes(scan.readBytes().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() })
        val uri = Uri.parse("content://backups.example/passmanager.pmvault")
        shadowOf(application.contentResolver).registerOutputStream(uri, ByteArrayOutputStream())

        model.settingsModel.export("the passphrase set on this export")
        model.settingsModel.writeExport(uri) {}

        assertEquals("The backup was saved without 1 damaged attachment that can't be read.", model.failure)
    }

    @Test
    fun `R-ATTACH-12 the settings remove the attachments that no longer open and no other`() {
        resetAppStorage(application)
        val model = AppModel(application, Dispatchers.Unconfined, createCost = Cheap)
        model.create(Passphrase)
        model.save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Passport", notes = SecretText.of(""))))
        repeat(2) { model.attachBytes(model.items.single(), "scan-$it.png", "image/png", ByteArray(100)) }
        var shown by mutableStateOf(true)
        rule.setContent {
            CompositionLocalProvider(LocalNotices provides rememberNotices()) {
                PassManagerTheme { if (shown) SettingsScreen(model.settingsModel, onBack = {}) }
            }
        }
        rule.onNodeWithText("unreadable", substring = true).assertDoesNotExist()
        shown = false
        rule.waitForIdle()

        // In its sealed details, which say whose it is.
        blobs.listFiles()!!.first().let { scan ->
            scan.writeBytes(scan.readBytes().also { it[100] = (it[100].toInt() xor 1).toByte() })
        }
        model.lock()
        model.unlock(Passphrase)
        shown = true
        rule.onNodeWithText("Remove 1 unreadable attachment").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(2, blobs.list()!!.size)
        rule.onNodeWithText("Remove").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("unreadable", substring = true).assertDoesNotExist()
        assertEquals(1, blobs.list()!!.size)
        assertEquals(1, model.listedAttachments(model.items.single()).size)
    }

    @Test
    fun `R-ATTACH-12 the settings say so when an unreadable attachment could not be removed`() {
        resetAppStorage(application)
        val model = AppModel(application, Dispatchers.Unconfined, createCost = Cheap)
        model.create(Passphrase)
        blobs.mkdirs()
        File(blobs, "0123456789abcdef").writeBytes(byteArrayOf(1))
        blobs.setWritable(false)
        var removed = false
        try {
            model.settingsModel.removeUnreadableAttachments { removed = true }
        } finally {
            blobs.setWritable(true)
        }

        assertEquals(false, removed)
        assertEquals("The unreadable attachments couldn't be removed. Try again.", model.failure)
        assertEquals(1, model.settingsModel.unreadableAttachments)
    }

    @Test
    fun `R-IMPORT-04 the import sheet says one attachment is damaged when the file carries one`() {
        rule.setContent {
            PassManagerTheme {
                ImportSheet(
                    added = 1,
                    replaced = 0,
                    attachmentsAdded = 1,
                    attachmentsDamaged = 1,
                    removed = emptyList(),
                    onCancel = {},
                    onApply = {},
                )
            }
        }

        rule.onNodeWithText("1 attachment in this file is damaged and won't be restored.").assertExists()
    }

    @Test
    fun `R-IMPORT-11 the import sheet says an entry stays deleted when it was deleted here later`() {
        rule.setContent {
            PassManagerTheme {
                ImportSheet(0, 0, 0, 0, emptyList(), deletedHere = 1, onCancel = {}, onApply = {})
            }
        }

        rule.onNodeWithText("1 entry in this file was deleted here later, so it stays deleted.").assertExists()
        rule.onNodeWithText("Everything in this file", substring = true).assertDoesNotExist()
    }

    @Test
    fun `R-ATTACH-07 the attachment folder keeps only finished files when unfinished ones are swept`() {
        blobs.deleteRecursively()
        val store = AndroidBlobFileStore(application)
        store.write("0123456789abcdef", byteArrayOf(1))
        File(blobs, "deadbeef.writing").writeBytes(byteArrayOf(1))

        store.sweepUnfinished()

        assertEquals(listOf("0123456789abcdef"), blobs.list()!!.toList())
    }

    @Test
    fun `R-EXPORT-01 the attachment folder lists only attachments when another file lies in it`() {
        blobs.deleteRecursively()
        val store = AndroidBlobFileStore(application)
        store.write("0123456789abcdef", byteArrayOf(1))
        File(blobs, "notes.txt").writeBytes(byteArrayOf(1))

        assertEquals(listOf("0123456789abcdef"), store.list())
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        val Cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)
    }
}
