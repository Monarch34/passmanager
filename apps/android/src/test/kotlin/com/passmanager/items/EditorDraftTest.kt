package com.passmanager.items

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.passmanager.app.AppModel
import com.passmanager.app.Root
import com.passmanager.app.Route
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.items
import com.passmanager.app.save
import com.passmanager.app.unlock
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.listedAttachments
import com.passmanager.ui.theme.PassManagerTheme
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
import kotlin.test.assertNotNull

/**
 * Two things build the editor's screen again while it is open: Android builds the whole activity again, or the
 * window grows to two panes. Both are played with the same [AppModel]. The window is wide, and the
 * application is drawn in a narrow part of it at first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w1000dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorDraftTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** Names a file by the last part of its address. */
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

    private var drawn by mutableStateOf(true)
    private var width by mutableStateOf(Narrow)

    private fun openEditor(kind: ItemCategory): AppHost {
        val app = AppHost(rule)
        app.model.create(Passphrase)
        assertEquals(AppModel.Phase.Unlocked, app.model.phase, app.model.failure)
        Robolectric.setupContentProvider(PickedFiles::class.java, Authority)
        app.model.open(Route.Editor(id = null, startAs = kind))
        rule.setContent {
            PassManagerTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.width(width).fillMaxHeight()) { if (drawn) Root(app.model) }
                }
            }
        }
        rule.waitForIdle()
        return app
    }

    /** As after a new font size or theme. */
    private fun buildTheScreenAgain() {
        drawn = false
        rule.waitForIdle()
        drawn = true
        rule.waitForIdle()
    }

    private fun pick(name: String) {
        val application = RuntimeEnvironment.getApplication()
        val uri = Uri.parse("content://$Authority/$name")
        shadowOf(application.contentResolver).registerInputStream(uri, ByteArrayInputStream(Content))
        rule.onNode(buttonNamed("Add file")).performScrollTo().performClick()
        val asked = shadowOf(rule.activity).nextStartedActivityForResult
        shadowOf(rule.activity).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri))
        rule.waitForIdle()
    }

    private fun AppHost.saved(title: String) = model.items.singleOrNull { it.payload.title == title }

    @Test
    fun `R-FLOW-12 what was typed is still there when the screen is built again`() {
        val app = openEditor(ItemCategory.LOGIN)
        app.edit.title("GitHub")
        app.edit.password("plum-orbit-candle")

        buildTheScreenAgain()
        rule.onNode(textFieldNamed("Title")).performScrollTo().assert(hasText("GitHub"))
        app.edit.save()

        val login = assertNotNull(app.saved("GitHub"), "the entry typed before the screen was built again was not saved")
        assertEquals("plum-orbit-candle", (login.payload as ItemPayload.Login).password.reveal { it })
    }

    @Test
    fun `R-FLOW-12 what was typed is still there when the window grows to two panes`() {
        val app = openEditor(ItemCategory.LOGIN)
        app.edit.title("GitHub")
        app.edit.password("plum-orbit-candle")

        width = Wide
        rule.waitForIdle()
        // Only two panes show the list beside the editor.
        rule.onNodeWithText("Your vault is empty").assertIsDisplayed()
        rule.onNode(textFieldNamed("Title")).performScrollTo().assert(hasText("GitHub"))
        app.edit.save()

        val login = assertNotNull(app.saved("GitHub"), "the entry typed before the window grew was not saved")
        assertEquals("plum-orbit-candle", (login.payload as ItemPayload.Login).password.reveal { it })
    }

    @Test
    fun `R-FLOW-12 a picked file still waits for Save when the screen is built again`() {
        val app = openEditor(ItemCategory.NOTE)
        app.edit.title("Home Wi-Fi")
        app.edit.note("Lovelace-5G")
        pick("router.txt")

        buildTheScreenAgain()
        app.edit.save()

        val note = assertNotNull(app.saved("Home Wi-Fi"), "the note was not saved")
        assertEquals(listOf("router.txt"), app.model.listedAttachments(note).map { it.filename })
    }

    @Test
    fun `R-FLOW-12 an editor closed without saving starts empty the next time`() {
        val app = openEditor(ItemCategory.LOGIN)
        app.edit.title("GitHub")
        rule.onNode(buttonNamed("Close")).performClick()
        rule.onNode(buttonNamed("Discard")).performClick()
        rule.waitForIdle()

        app.model.open(Route.Editor(id = null, startAs = ItemCategory.LOGIN))
        rule.waitForIdle()
        rule.onNode(textFieldNamed("Title")).performScrollTo().assert(hasText(""))
    }

    @Test
    fun `R-FLOW-12 what was typed is still there when a second entry is started from the list beside it`() {
        val app = openEditor(ItemCategory.LOGIN)
        app.model.save(VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, ItemPayload.Login("Netflix")))
        width = Wide
        app.edit.title("GitHub")
        rule.onNode(buttonNamed("Show the password")).performScrollTo().performClick()

        app.list.search("Spotify")
        rule.onNode(buttonNamed("Add “Spotify”")).performClick()
        rule.waitForIdle()
        rule.onNode(textFieldNamed("Title")).performScrollTo().assert(hasText("Spotify"))
        // A form of its own, not the first one with other words in it.
        rule.onNode(buttonNamed("Show the password")).assertExists()
        rule.onNode(buttonNamed("Close")).performClick()
        rule.waitForIdle()

        rule.onNode(textFieldNamed("Title")).performScrollTo().assert(hasText("GitHub"))
    }

    @Test
    @Config(qualifiers = "w411dp-h500dp")
    fun `R-FLOW-42 why nothing was saved is said where it is seen from the end of the form`() {
        val app = openEditor(ItemCategory.LOGIN)
        val netflix = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, ItemPayload.Login("Netflix", password = SecretText.of("old")))
        app.model.save(netflix)
        app.model.open(Route.Editor(netflix.id.value))
        rule.waitForIdle()
        app.model.save(netflix.copy(payload = ItemPayload.Login("Netflix", password = SecretText.of("new"))))
        rule.onNode(buttonNamed("Add file")).performScrollTo()
        app.edit.save()

        rule.onNodeWithText("This entry was changed while you were editing it", substring = true).assertIsDisplayed()
    }

    @Test
    fun `R-FLOW-42 what was typed is still there when the entry is deleted and Save brings it back`() {
        val app = openEditor(ItemCategory.LOGIN)
        val netflix = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, ItemPayload.Login("Netflix", password = SecretText.of("old")))
        app.model.save(netflix)
        app.model.open(Route.Editor(netflix.id.value))
        rule.waitForIdle()
        app.edit.title("Netflix family")

        app.model.itemsModel.delete(netflix.id)
        rule.waitForIdle()
        rule.onNode(textFieldNamed("Title")).performScrollTo().assert(hasText("Netflix family"))
        app.edit.save()

        assertEquals(netflix.id, assertNotNull(app.saved("Netflix family")).id)
    }

    @Test
    fun `R-FLOW-12 locking lets go of what was typed`() {
        val app = openEditor(ItemCategory.LOGIN)
        app.edit.title("GitHub")
        app.edit.password("plum-orbit-candle")

        app.model.lock()
        rule.waitForIdle()
        app.model.unlock(Passphrase)
        rule.waitForIdle()
        app.model.open(Route.Editor(id = null, startAs = ItemCategory.LOGIN))
        rule.waitForIdle()
        rule.onNode(textFieldNamed("Title")).performScrollTo().assert(hasText(""))
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        const val Authority = "com.passmanager.test.drafts"
        val Content = "SSID Lovelace-5G".encodeToByteArray()
        val Narrow: Dp = 411.dp
        val Wide: Dp = 1000.dp
    }
}
