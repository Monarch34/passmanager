package com.passmanager.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.passmanager.app.attachBytes
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.save
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.items.AddEditItemScreen
import com.passmanager.items.ItemDetailScreen
import com.passmanager.items.attachments.AttachmentViewerScreen
import com.passmanager.settings.CostlyImportSheet
import com.passmanager.settings.ImportSheet
import com.passmanager.settings.LockAfterSheet
import com.passmanager.settings.PassphraseSheet
import com.passmanager.settings.RemoveUnreadableSheet
import com.passmanager.settings.SettingsScreen
import com.passmanager.tools.ScreenRenderer
import com.passmanager.app.AppModel
import com.passmanager.ui.listedAttachments
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** Each sheet is drawn over the screen that raises it, as in the application. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class SettingsAndAttachmentsRenderTest {

    private fun item(payload: ItemPayload) = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload = payload)

    private fun openVault(): Pair<AppModel, VaultItem> {
        val model = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)
        model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        val passport = item(ItemPayload.Identity(
            "Passport",
            firstName = "Ayşe",
            lastName = "Yılmaz",
            email = "ayse@example.com",
        ))
        model.save(passport)
        return model to passport
    }

    /** A made-up document with enough shape to judge fit and colour. */
    private fun documentPng(): ByteArray {
        val bitmap = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(0xE8, 0xE4, 0xD8))
            val ink = Paint(Paint.ANTI_ALIAS_FLAG)
            ink.color = Color.rgb(0x7F, 0x1D, 0x1D)
            drawRect(0f, 0f, 1200f, 140f, ink)
            ink.color = Color.rgb(0xB0, 0xA8, 0x98)
            drawRoundRect(RectF(60f, 200f, 380f, 620f), 24f, 24f, ink)
            ink.color = Color.rgb(0x44, 0x40, 0x3A)
            for (row in 0 until 6) drawRect(440f, 220f + row * 64f, 1100f - row * 60f, 250f + row * 64f, ink)
            ink.color = Color.rgb(0x2B, 0x2B, 0x2B)
            drawRect(60f, 680f, 1140f, 700f, ink)
            drawRect(60f, 730f, 1140f, 750f, ink)
        }
        return ByteArrayOutputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
    }

    @Test
    fun `an entry with attachments, and each kind opened`() {
        val (model, passport) = openVault()
        model.attachBytes(passport, "passport-scan.png", "image/png", documentPng())
        model.attachBytes(
            passport,
            "recovery-codes.txt",
            "text/plain",
            ("Recovery codes for the Passport account\n\n" +
                (1..10).joinToString("\n") { "  %04d-%04d".format(it * 1379 % 10000, it * 7919 % 10000) } +
                "\n\nEach code works once. İstanbul şubesi, güncellendi.").encodeToByteArray(),
        )
        model.attachBytes(passport, "contract.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", ByteArray(2048) { it.toByte() })

        val attachments = model.listedAttachments(passport)
        assertEquals(3, attachments.size, model.failure)

        ScreenRenderer.drawEverywhere("vault-detail-attachments") {
            ItemDetailScreen(model.itemsModel, passport, onEdit = {}, onOpen = {}, onBack = {})
        }
        for ((name, file) in listOf(
            "viewer-image" to "passport-scan.png",
            "viewer-text" to "recovery-codes.txt",
            "viewer-unavailable" to "contract.docx",
        )) {
            val attachment = attachments.first { it.filename == file }
            ScreenRenderer.drawEverywhere(name) {
                AttachmentViewerScreen(
                    attachment,
                    preview = { model.itemsModel.preview(attachment) },
                    onBack = {},
                    decoding = Dispatchers.Unconfined,
                )
            }
        }
    }

    @Test
    fun `every question settings can ask`() {
        val (model, _) = openVault()
        ScreenRenderer.drawEverywhere("sheet-change-passphrase") {
            Box(Modifier.fillMaxSize()) {
                SettingsScreen(model.settingsModel) {}
                PassphraseSheet(
                    title = "Change passphrase",
                    body = "Backups you've already exported keep their own passphrases.",
                    confirm = "Change",
                    askCurrent = true,
                    onCancel = {},
                    onSubmit = { _, _ -> },
                )
            }
        }
        ScreenRenderer.drawEverywhere("sheet-lock-after") {
            Box(Modifier.fillMaxSize()) {
                SettingsScreen(model.settingsModel) {}
                LockAfterSheet(model.settingsModel.lockChoices, chosen = 5, onCancel = {}, onChoose = {})
            }
        }
        ScreenRenderer.drawEverywhere("sheet-export") {
            Box(Modifier.fillMaxSize()) {
                SettingsScreen(model.settingsModel) {}
                PassphraseSheet(
                    title = "Protect the export",
                    body = "Choose a passphrase for this file. You'll need it to restore the backup, " +
                        "and it can't be recovered.",
                    confirm = "Export",
                    onCancel = {},
                    onSubmit = { _, _ -> },
                )
            }
        }
        ScreenRenderer.drawEverywhere("sheet-import-preview") {
            Box(Modifier.fillMaxSize()) {
                SettingsScreen(model.settingsModel) {}
                ImportSheet(
                    added = 12,
                    replaced = 3,
                    attachmentsAdded = 2,
                    attachmentsDamaged = 1,
                    removed = listOf("Old router", "Şirket e-postası"),
                    newerHere = 4,
                    deletedHere = 1,
                    onCancel = {},
                    onApply = {},
                )
            }
        }
        ScreenRenderer.drawEverywhere("sheet-import-nothing") {
            Box(Modifier.fillMaxSize()) {
                SettingsScreen(model.settingsModel) {}
                ImportSheet(0, 0, 0, 0, emptyList(), onCancel = {}, onApply = {})
            }
        }
        ScreenRenderer.drawEverywhere("sheet-import-deleted-here") {
            Box(Modifier.fillMaxSize()) {
                SettingsScreen(model.settingsModel) {}
                ImportSheet(0, 0, 0, 0, emptyList(), deletedHere = 1, onCancel = {}, onApply = {})
            }
        }
        ScreenRenderer.drawEverywhere("sheet-remove-unreadable") {
            Box(Modifier.fillMaxSize()) {
                SettingsScreen(model.settingsModel) {}
                RemoveUnreadableSheet(count = 2, onCancel = {}, onRemove = {})
            }
        }
        ScreenRenderer.drawEverywhere("sheet-import-costly") {
            Box(Modifier.fillMaxSize()) {
                SettingsScreen(model.settingsModel) {}
                CostlyImportSheet(memoryMib = 256, passes = 16, onCancel = {}, onOpen = {})
            }
        }
    }

    @Test
    fun `the editor for the kinds not drawn yet`() {
        val (model, passport) = openVault()
        model.save(item(ItemPayload.Bank("Demo Bank", bankName = "Demo", accountNumber = SecretText.of("TR00 0000"), password = SecretText.of("1234"))))
        model.save(item(ItemPayload.Note("Wi-Fi", notes = SecretText.of("the router password is on the fridge"))))
        ScreenRenderer.drawEverywhere("vault-editor-identity") {
            AddEditItemScreen(model.itemsModel, existing = passport, onDone = {})
        }
        ScreenRenderer.drawEverywhere("vault-editor-bank") {
            AddEditItemScreen(model.itemsModel, existing = model.items.first { it.payload.title == "Demo Bank" }, onDone = {})
        }
        val note = model.items.first { it.payload.title == "Wi-Fi" }
        ScreenRenderer.drawEverywhere("vault-editor-note") {
            AddEditItemScreen(model.itemsModel, existing = note, onDone = {})
        }
        // The one kind whose attachments are the content rather than an extra.
        model.attachBytes(note, "backup-qr.png", "image/png", documentPng())
        model.attachBytes(note, "2fa-seed.txt", "text/plain", "seed: abcd efgh ijkl".encodeToByteArray())
        ScreenRenderer.drawEverywhere("vault-editor-note-attachments") {
            AddEditItemScreen(model.itemsModel, existing = note, onDone = {})
        }
    }
}
