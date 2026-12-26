package com.passmanager.items.attachments

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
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
 * An opened attachment stands in for the screen it was opened from, and gives it back as it was.
 *
 * It is drawn in place of that screen rather than as a screen of its own. So it has to answer
 * back itself, or back went to whatever answered next: the entry was closed with it, or the
 * editor was left (R-ATTACH-03). And it has to really take the place: drawn over a screen that is
 * still there, that screen shows through it, takes its taps and is read out to a screen reader
 * (R-ATTACH-04).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AttachmentBackTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val file = "recovery-codes.txt"
    private val viewer = hasContentDescription("Back to the entry")

    private fun noteWithAFile(app: AppHost, notes: String = "Router label, back side."): VaultItem {
        app.model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, app.model.phase, app.model.failure)
        val note = VaultItem(
            ItemId.random(),
            createdAt = 1,
            updatedAt = 1,
            payload = ItemPayload.Note("Home Wi-Fi", notes = SecretText.of(notes)),
        )
        app.model.save(note)
        app.model.attachBytes(note, file, "text/plain", "1111-2222".encodeToByteArray())
        return note
    }

    private fun pressBack() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun `R-ATTACH-03 back on a file opened from an entry closes the file and shows the entry again`() {
        val app = AppHost(rule)
        val note = noteWithAFile(app)
        app.model.open(Route.Entry(note.id.value))
        app.launch()

        rule.onNodeWithText(file).performScrollTo().performClick()
        rule.onNode(viewer).assertExists()

        pressBack()

        rule.onNode(viewer).assertDoesNotExist()
        assertEquals(Route.Entry(note.id.value), app.model.route, "the entry is still open")
        app.detail.showsTitle("Home Wi-Fi")
    }

    @Test
    fun `R-ATTACH-03 back on a file opened in the editor closes the file and leaves the editor open`() {
        val app = AppHost(rule)
        val note = noteWithAFile(app)
        app.model.open(Route.Entry(note.id.value))
        app.model.open(Route.Editor(note.id.value))
        app.launch()

        // Opened the way a screen reader opens it, not by a tap at the tile's centre: what is
        // asked here is what back does once it is open.
        rule.onNodeWithContentDescription("Open $file")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(viewer).assertExists()

        pressBack()

        rule.onNode(viewer).assertDoesNotExist()
        assertEquals(Route.Editor(note.id.value), app.model.route, "the editor is still open")
    }

    // A note long enough to put the file below the fold, so that "where it was left" means something.
    private val longNotes = (1..40).joinToString("\n") { "Line $it of the router's label." }

    @Test
    @Config(qualifiers = "w411dp-h480dp")
    fun `R-ATTACH-04 a file opened from an entry takes its place and the entry comes back where it was left`() {
        val app = AppHost(rule)
        val note = noteWithAFile(app)
        // The entry keeps its note hidden, so it is files, on a short screen, that make the page
        // longer than the screen.
        (1..7).forEach { app.model.attachBytes(note, "page-$it.txt", "text/plain", byteArrayOf(1)) }
        app.model.open(Route.Entry(note.id.value))
        app.launch()

        // Whichever file the page puts last, not a name: files added in one millisecond have no order.
        val files = rule.onAllNodes(hasText(".txt", substring = true), useUnmergedTree = true)
        val lowest = files.fetchSemanticsNodes().last().config[SemanticsProperties.Text].single().text
        rule.onNodeWithText(lowest).assertIsNotDisplayed()
        rule.onNodeWithText(lowest).performScrollTo().performClick()
        rule.onNode(viewer).assertExists()
        rule.onNodeWithContentDescription("Edit entry").assertDoesNotExist()

        pressBack()

        rule.onNodeWithText(lowest).assertIsDisplayed()
    }

    @Test
    fun `R-ATTACH-04 a file opened in the editor takes its place and the editor comes back as it was left`() {
        val app = AppHost(rule)
        val note = noteWithAFile(app, longNotes)
        app.model.open(Route.Entry(note.id.value))
        app.model.open(Route.Editor(note.id.value))
        app.launch()

        rule.onNodeWithText("Home Wi-Fi").performTextReplacement("Home Wi-Fi 5G")
        val tile = rule.onNodeWithContentDescription("Open $file")
        tile.assertIsNotDisplayed()
        // The page itself, to its end: the tiles have a scrolling row of their own, and scrolling
        // "to the tile" would move only that.
        rule.onNode(keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasContentDescription("Open $file")))
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, Float.MAX_VALUE) }
        tile.assertIsDisplayed()
        tile.performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(viewer).assertExists()
        rule.onNodeWithText("Edit entry").assertDoesNotExist()
        rule.onNodeWithText("Save").assertDoesNotExist()
        rule.onNodeWithText("Home Wi-Fi 5G").assertDoesNotExist()

        pressBack()

        rule.onNodeWithContentDescription("Open $file").assertIsDisplayed()
        rule.onNodeWithText("Home Wi-Fi 5G").assertExists()
    }
}
