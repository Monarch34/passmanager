package com.passmanager.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.tools.Phones
import com.passmanager.tools.ScreenRenderer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * How tall the things you type into actually are.
 *
 * Written because they were wrong and nobody could see it: a field whose height comes out of its
 * padding plus whatever line height the theme happens to give it is a number nobody chose, and
 * the screens ended up with fields of three different heights that all looked "about right" in a
 * picture. So the height is measured, in density-independent pixels, and pinned.
 *
 * The rule the numbers express: a single-line field is exactly [Metrics.Size.FIELD] tall at the
 * default font size, and **grows** from there when the system font is larger. A fixed height
 * would clip the text of the people who need it biggest.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class FieldSizeTest {

    @Test
    fun `a single-line field is the field height`() {
        assertEquals(Metrics.Size.FIELD, measure { PanelField("Label", "", {}, it) })
        assertEquals(Metrics.Size.FIELD, measure { SearchPill("", {}, it) })
    }

    @Test
    fun `R-ACCESS-10 a field with a control in it is as tall as one without at every text size`() {
        for (scale in listOf(1f, 1.3f, 2f)) {
            assertEquals(
                measure(scale) { PanelField("Label", "", {}, it) },
                measure(scale) {
                    PanelField("Label", "", {}, it, secret = true, trailing = { IconAction(Glyphs.SHOW, "Show", onClick = {}) })
                },
                "at $scale",
            )
        }
    }

    @Test
    fun `a button is as tall as a field, so a form does not step up and down`() {
        assertEquals(Metrics.Size.FIELD, measure { PrimaryButton("Save", {}, it) })
    }

    @Test
    fun `a field for several lines is taller, and says so once`() {
        assertEquals(Metrics.Size.FIELD_MULTILINE, measure { PanelField("Notes", "", {}, it, singleLine = false) })
    }

    @Test
    fun `every field grows with the system font rather than clipping it`() {
        val ordinary = measure { PanelField("Label", "", {}, it) }
        val large = measure(fontScale = 2f) { PanelField("Label", "", {}, it) }
        assertTrue(large > ordinary, "a field at twice the font size is still $large dp")
    }

    @Test
    fun `R-FLOW-34 a field is as tall while its secret is hidden as when it is shown`() {
        // At a text size at which nothing but its two lines makes the field as tall as it is.
        fun height(revealed: Boolean) =
            measure(fontScale = 2f) { PanelField("Passphrase", "correct horse", {}, it, secret = true, revealed = revealed) }
        assertEquals(height(revealed = true), height(revealed = false))
    }

    /** Composes one thing on the small phone and returns its height in dp. */
    private fun measure(fontScale: Float = 1f, content: @Composable (Modifier) -> Unit): Int {
        var height = 0
        ScreenRenderer.render(Phones.first(), dark = false, hasCamera = true, fontScale = fontScale) {
            val density = LocalDensity.current
            // Padded like a screen, so the field is asked for the width it really gets.
            Column(Modifier.padding(horizontal = Metrics.Space.GUTTER.dp)) {
                content(
                    Modifier.onGloballyPositioned {
                        height = with(density) { it.size.height.toDp() }.value.toInt()
                    }
                )
            }
        }
        return height
    }
}
