package com.passmanager.items.attachments

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.passmanager.app.AppModel
import com.passmanager.app.Route
import com.passmanager.app.attachBytes
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.save
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.listedAttachments
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the editor does with a file is held in the editor until Save, like everything else
 * typed into it (R-ATTACH-06): a new entry takes files before it exists, Save writes them with
 * it, and an editor closed without saving leaves the vault as it found it.
 *
 * The file is picked the way the owner picks one: the editor's own button, the system
 * picker's answer delivered back to the activity, the editor reading what it names.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorAttachmentDraftTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** Names a picked file the way a document provider does: by the last part of its address. */
    class PickedFiles : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                addRow(arrayOf<Any>(uri.lastPathSegment.orEmpty(), Content.size.toLong()))
            }
        override fun getType(uri: Uri): String = "text/plain"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private val application = RuntimeEnvironment.getApplication()
    private val kept = "recovery-codes.txt"
    private val picked = "wifi-card.txt"

    private fun openVault(): AppHost {
        val app = AppHost(rule)
        app.model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, app.model.phase, app.model.failure)
        Robolectric.setupContentProvider(PickedFiles::class.java, Authority)
        return app
    }

    /** A note already holding [kept], open in the editor. */
    private fun editorOnANoteWithAFile(): Pair<AppHost, VaultItem> {
        val app = openVault()
        val note = VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Home Wi-Fi", notes = SecretText.of("Lovelace-5G")))
        app.model.save(note)
        app.model.attachBytes(note, kept, "text/plain", "1111-2222".encodeToByteArray())
        app.model.open(Route.Entry(note.id.value))
        app.model.open(Route.Editor(note.id.value))
        app.launch()
        return app to note
    }

    /** Presses "Add file" and answers the system picker with [name]. */
    private fun pick(name: String) {
        val uri = Uri.parse("content://$Authority/$name")
        shadowOf(application.contentResolver).registerInputStream(uri, ByteArrayInputStream(Content))
        rule.onNode(buttonNamed("Add file")).performScrollTo().performClick()
        val asked = shadowOf(rule.activity).nextStartedActivityForResult
        shadowOf(rule.activity).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri))
        rule.waitForIdle()
    }

    private fun AppHost.filesOn(item: VaultItem) = model.listedAttachments(item).map { it.filename }

    @Test
    fun `R-ATTACH-06 a new entry takes a file before it is saved and Save writes the file with it`() {
        val app = openVault()
        app.model.open(Route.Editor(null, startAs = ItemCategory.NOTE))
        app.launch()
        app.edit.title("Home Wi-Fi")
        app.edit.note("Lovelace-5G")

        pick(picked)

        rule.onNodeWithContentDescription("Open $picked").assertExists()
        assertTrue(app.model.items.isEmpty(), "nothing is written before Save")

        app.edit.save()

        val saved = app.model.items.single()
        assertEquals("Home Wi-Fi", saved.payload.title)
        assertEquals(listOf(picked), app.filesOn(saved))
    }

    @Test
    fun `R-ATTACH-06 a file removed in the editor leaves the tiles at once and the vault only on Save`() {
        val (app, note) = editorOnANoteWithAFile()

        rule.onNodeWithContentDescription("Remove $kept").performClick()

        rule.onNodeWithContentDescription("Open $kept").assertDoesNotExist()
        assertEquals(listOf(kept), app.filesOn(note), "nothing is removed before Save")

        app.edit.save()

        assertEquals(emptyList(), app.filesOn(note))
    }

    @Test
    fun `R-ATTACH-06 closing the editor without saving asks first and writes nothing added or removed`() {
        val (app, note) = editorOnANoteWithAFile()
        rule.onNodeWithContentDescription("Remove $kept").performClick()
        pick(picked)

        rule.onNode(hasContentDescription("Close")).performClick()
        rule.onNodeWithText("Discard").performClick()
        rule.waitForIdle()

        assertEquals(listOf(kept), app.filesOn(note))
    }

    private companion object {
        const val Authority = "picked.files"
        val Content = "WPA2 key: 4417 9921".encodeToByteArray()
    }
}
