package com.passmanager.items.attachments

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.takeInsets
import com.passmanager.ui.theme.PassManagerTheme
import com.passmanager.vault.Attachment
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An opened attachment between the bar over it and the buttons the phone is moved with. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AttachmentViewerTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(content: @Composable () -> Unit) {
        rule.setContent { PassManagerTheme(dark = true, content = content) }
        rule.takeInsets { px -> setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(48.dp))) }
    }

    private fun open(preview: Preview) = show {
        AttachmentViewerScreen(
            Attachment("scan", "scan", "", 1, createdAt = 0, thumbnail = null),
            preview = { preview },
            onBack = {},
            decoding = Dispatchers.Unconfined,
        )
    }

    private fun endsAboveTheButtons(last: SemanticsMatcher) {
        rule.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 1_000_000f) }
        val bottom = rule.onNode(last).getUnclippedBoundsInRoot().bottom
        assertTrue(bottom <= 592.dp, "it ends at $bottom, and the buttons begin at 592 dp")
    }

    @Test
    fun `R-ACCESS-09 the end of a text file can be read above the navigation buttons`() {
        open(Preview.Words((1..200).joinToString("\n") { "line $it" }, truncated = false))
        endsAboveTheButtons(hasText("line 200", substring = true))
    }

    @Test
    fun `R-ACCESS-09 the last page of a document can be read above the navigation buttons`() {
        val pages = object : PageSource {
            override val pageCount = 3
            override suspend fun render(index: Int, widthPx: Int) = paper(widthPx, widthPx)
            override suspend fun renderPart(index: Int, pageWidthPx: Int, part: IntRect) = paper(part.width, part.height)
            private fun paper(width: Int, height: Int) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        show { PdfPages(pages, Dispatchers.Unconfined) }
        endsAboveTheButtons(hasContentDescription("Page 3 of 3"))
    }

    @Test
    fun `R-ACCESS-09 a picture is fitted above the navigation buttons`() {
        open(Preview.Picture(ImageBitmap(400, 900)))
        assertTrue(rule.onNode(hasContentDescription("scan")).getUnclippedBoundsInRoot().bottom <= 592.dp)
    }

    @Test
    fun `R-ATTACH-03 a picture zoomed in does not cover the way back in the bar`() {
        open(Preview.Picture(Bitmap.createBitmap(400, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }.asImageBitmap()))
        rule.onNode(hasContentDescription("scan")).performTouchInput {
            pinch(
                center - Offset(20f, 0f), center - Offset(150f, 0f),
                center + Offset(20f, 0f), center + Offset(150f, 0f),
            )
        }
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        fun lightAt(down: Dp) = pixels[pixels.width / 2, with(rule.density) { down.roundToPx() }].luminance()
        assertTrue(lightAt(320.dp) > 0.95f, "the picture is not where it was zoomed")
        assertTrue(lightAt(8.dp) < 0.05f, "the picture is over the bar")
    }

    /** A picture of two halves, red and blue, brought closer by a double tap [at] a place across the screen. */
    private fun openZoomed(at: Dp) {
        val halves = Bitmap.createBitmap(400, 900, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until width) for (y in 0 until height) setPixel(x, y, if (x < width / 2) Color.RED else Color.BLUE)
        }
        open(Preview.Picture(halves.asImageBitmap()))
        doubleTap(at)
    }

    // On the screen and not on the picture, whose own places move with it.
    private fun doubleTap(at: Dp) = rule.onRoot().performTouchInput { doubleClick(Offset(at.toPx(), centerY)) }

    private fun colourAt(across: Dp): Int {
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        return pixels[with(rule.density) { across.roundToPx() }, pixels.height / 2].toArgb()
    }

    @Test
    fun `R-ATTACH-11 a double tap brings a picture closer where it was tapped and a second one fits it again`() {
        openZoomed(at = 120.dp)
        assertEquals(Color.RED, colourAt(210.dp), "the tapped half did not grow about the tap")
        doubleTap(120.dp)
        assertEquals(Color.BLUE, colourAt(210.dp), "the picture is not back where it was")
    }

    @Test
    fun `R-ATTACH-11 a picture brought closer cannot be dragged off the screen`() {
        openZoomed(at = 120.dp)
        repeat(4) {
            rule.onRoot().performTouchInput { swipe(centerLeft + Offset(9f, 0f), centerRight - Offset(9f, 0f), 200) }
            rule.onRoot().performTouchInput { swipe(center, bottomCenter - Offset(0f, 60.dp.toPx()), 200) }
        }
        assertEquals(Color.RED, colourAt(4.dp), "nothing of the picture is left at the edge")
    }
}
