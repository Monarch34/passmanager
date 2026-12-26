package com.passmanager.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.passmanager.items.AttachmentThumbnail
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.layoutsOf
import com.passmanager.ui.theme.PassManagerTheme
import com.passmanager.vault.Attachment
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Letters that are part of a small drawing stay inside it at Android's largest text size.
 *
 * The drawings keep their size when the text grows, so letters that grew with it would break
 * onto a second line or be cut off at the drawing's edge.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DrawingLettersTest {

    @get:Rule
    val rule = createComposeRule()

    private fun file(name: String) = Attachment(
        id = name,
        filename = name,
        mimeType = "application/octet-stream",
        size = 967,
        createdAt = 0,
        thumbnail = null,
    )

    @Test
    fun `R-ACCESS-04 the letters in a file's row and a file's tile stay whole at the largest text`() {
        atLargestText {
            AttachmentThumbnail(file("statement.pdf"))
            // Four letters, the most a tile shows.
            AttachmentTiles(listOf(file("notes.docx")), onOpen = {}, onRemove = {})
        }

        val drawn = listOf("the row's PDF" to "PDF", "the tile's DOCX" to "DOCX")
            .flatMap { (what, letters) -> rule.layoutsOf(letters).map { what to it } }
        assertEquals(2, drawn.size, "the row and the tile are both drawn")
        drawn.forEach { (what, layout) ->
            assertEquals(1, layout.lineCount, "$what stays on one line")
            // Not hasVisualOverflow: that also counts a line laid out at the drawing's width and
            // then drawn narrower, which is what a short word in a wide box always is.
            assertFalse(layout.didOverflowHeight, "$what is not cut off at the bottom of its drawing")
        }
    }

    @Test
    fun `R-ACCESS-04 the form's small card keeps its shape and the letters in it at the largest text`() {
        val print = CardPrint("Bonus Gold", List(4) { "4111" }, "12/29", "A. CARDHOLDER", "•••", codeOnFront = false)
        atLargestText {
            Box(Modifier.testTag("card")) {
                SmallVirtualCard(CardLook(Color.Black, null, "VISA", null), print, back = false, width = 150.dp)
            }
        }
        // Text that grew would push the card past the height of a real one of its width.
        rule.onNodeWithTag("card").assertHeightIsEqualTo(95.dp)
    }

    /** Android's font-size setting reaches 2.0; a screen has to hold at that. */
    private fun atLargestText(content: @Composable () -> Unit) {
        rule.setContent {
            PassManagerTheme(false) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    Column { content() }
                }
            }
        }
        rule.waitForIdle()
    }
}
