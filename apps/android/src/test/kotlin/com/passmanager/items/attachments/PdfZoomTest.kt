package com.passmanager.items.attachments

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.theme.PassManagerTheme
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A document is read at the size the owner needs, and read sharp at that size. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfZoomTest {

    @get:Rule
    val rule = createComposeRule()

    /** Two A4 pages that remember how wide each page was, whole or in part, when drawn. */
    private class Pages : PageSource {
        val whole = mutableListOf<Int>()
        val parts = mutableListOf<Int>()
        override val pageCount = 2

        override suspend fun render(index: Int, widthPx: Int): Bitmap {
            whole += widthPx
            return paper(widthPx, widthPx * 297 / 210)
        }

        override suspend fun renderPart(index: Int, pageWidthPx: Int, part: IntRect): Bitmap {
            parts += pageWidthPx
            return paper(part.width, part.height)
        }

        private fun paper(width: Int, height: Int) =
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
    }

    private val viewer = "viewer"

    private fun show(pages: Pages) {
        rule.setContent {
            PassManagerTheme(false) {
                Box(Modifier.size(360.dp, 640.dp).testTag(viewer)) { PdfPages(pages, Dispatchers.Unconfined) }
            }
        }
        settle()
    }

    /** Lets the gesture finish, and then the page stand still long enough to be drawn sharp. */
    private fun settle() {
        repeat(2) {
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
        }
    }

    /** How wide the first page is laid out, in pixels. */
    private fun pageWidth(): Int = rule.onNodeWithContentDescription("Page 1 of 2").fetchSemanticsNode().size.width

    private val fit: Int get() = with(rule.density) { 360.dp.roundToPx() }

    @Test
    fun `R-ATTACH-02 a double tap zooms in, draws what is on screen at that size, and a second zooms back out`() {
        val pages = Pages()
        show(pages)
        assertEquals(fit, pageWidth())

        rule.onNodeWithTag(viewer).performTouchInput { doubleClick(center) }
        settle()

        val zoomed = pageWidth()
        assertTrue(zoomed >= fit * 2, "a double tap zooms in: the page is $zoomed px wide, the screen $fit")
        assertTrue(pages.parts.isNotEmpty(), "the zoomed page is drawn again at its new size, not stretched")
        assertTrue(pages.parts.all { it == zoomed }, "drawn ${pages.parts} wide for a page $zoomed wide")
        assertTrue(pages.whole.all { it == fit }, "only the part on screen is drawn large: ${pages.whole}")

        rule.onNodeWithTag(viewer).performTouchInput { doubleClick(center) }
        settle()
        assertEquals(fit, pageWidth())
    }

    @Test
    fun `R-ATTACH-02 pinching out zooms the document in, and pinching in brings it back to the screen's width`() {
        val pages = Pages()
        show(pages)

        rule.onNodeWithTag(viewer).performTouchInput {
            pinch(
                center - Offset(40f, 0f), center - Offset(240f, 0f),
                center + Offset(40f, 0f), center + Offset(240f, 0f),
            )
        }
        settle()
        val zoomed = pageWidth()
        assertTrue(zoomed > fit * 2, "pinching out zooms in: the page is $zoomed px wide, the screen $fit")
        assertTrue(pages.parts.any { it == zoomed }, "the zoomed page is drawn at its new size: ${pages.parts}")

        rule.onNodeWithTag(viewer).performTouchInput {
            pinch(
                center - Offset(300f, 0f), center - Offset(20f, 0f),
                center + Offset(300f, 0f), center + Offset(20f, 0f),
            )
        }
        settle()
        assertEquals(fit, pageWidth(), "pinched in, the page comes back to the screen's width and no smaller")
    }
}
