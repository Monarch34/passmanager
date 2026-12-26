package com.passmanager.items.attachments

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.passmanager.app.AppModel
import com.passmanager.app.Route
import com.passmanager.app.attachBytes
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.save
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.tools.ScreenRenderer
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * In the editor a tap on an attachment's tile opens it, and only the tile's own corner button
 * removes it (R-ATTACH-05).
 *
 * Both are real taps at the middle of what is touched, not semantics actions: the fault this
 * guards against was a removal target laid over the middle of the tile, which a screen reader
 * never meets and a finger always does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorAttachmentTouchTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val file = "recovery-codes.txt"
    private val viewer = hasContentDescription("Back to the entry")
    private val removeQuestion = "Remove this attachment?"

    private fun editorWithAFile(): AppHost {
        val app = AppHost(rule)
        app.model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, app.model.phase, app.model.failure)
        val note = VaultItem(
            ItemId.random(),
            createdAt = 1,
            updatedAt = 1,
            payload = ItemPayload.Note("Home Wi-Fi", notes = SecretText.of("Router label, back side.")),
        )
        app.model.save(note)
        app.model.attachBytes(note, file, "text/plain", "1111-2222".encodeToByteArray())
        app.model.open(Route.Entry(note.id.value))
        app.model.open(Route.Editor(note.id.value))
        app.launch()
        return app
    }

    @Test
    fun `R-ATTACH-05 a tap on the middle of a tile in the editor opens the file and asks nothing`() {
        editorWithAFile()
        val tile = rule.onNodeWithContentDescription("Open $file")
        tile.assertIsDisplayed()

        tile.performClick()

        rule.onNodeWithText(removeQuestion).assertDoesNotExist()
        rule.onNode(viewer).assertExists()
    }

    @Test
    fun `R-ATTACH-05 the corner button of a tile in the editor takes the tile away and opens nothing`() {
        editorWithAFile()
        val remove = rule.onNodeWithContentDescription("Remove $file")
        remove.assertIsDisplayed()

        remove.performClick()

        // The question first: while one is up, the screen under it is hidden from this tree,
        // and the tile would read as gone even though nothing took it away.
        rule.onNodeWithText(removeQuestion).assertDoesNotExist()
        rule.onNodeWithContentDescription("Open $file").assertDoesNotExist()
        rule.onNode(viewer).assertDoesNotExist()
    }

    @Test
    fun `R-ACCESS-01 the button that removes a file from an entry says which file`() {
        editorWithAFile().model.back()

        rule.onNodeWithContentDescription("Edit entry").assertExists()
        rule.onNodeWithContentDescription("Remove $file").assertExists()
    }
}
