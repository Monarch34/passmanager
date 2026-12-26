package com.passmanager.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.passmanager.design.GlyphPaths
import com.passmanager.design.Metrics

/**
 * A glyph from the shared vocabulary, drawn from its path data.
 *
 * This is the whole icon layer: this one file instead of a library of eleven thousand
 * classes, which measured +6.4 MB on the debug APK to draw thirty shapes. `core/design` holds
 * the geometry as text and the desktop turns the same strings into the same curves, so the two
 * applications cannot drift.
 *
 * [label] is not optional by accident. An icon-only control is unusable with a screen reader
 * unless something says what it does, and the compiler is a better reminder than a review.
 * Pass null only for a glyph that repeats a word already beside it.
 */
@Composable
fun Glyph(
    name: String,
    label: String?,
    modifier: Modifier = Modifier,
    size: Int = Metrics.Size.GLYPH,
    tint: Color = LocalContentColor.current,
) {
    Icon(painters.getOrPut(name) { GlyphPainter(name) }, contentDescription = label, modifier.size(size.dp), tint = tint)
}

/**
 * One painter for each glyph, for as long as the application runs. Compose's own painter for a
 * vector belongs to the one place it is drawn and first draws itself into a bitmap: the list
 * paid for that again with every row that scrolled into sight.
 */
private val painters = HashMap<String, GlyphPainter>()

private class GlyphPainter(name: String) : Painter() {
    private val path = PathParser().parsePathString(requireNotNull(GlyphPaths.of(name)) { "no glyph named \"$name\"" }).toPath()

    // Mirrored in a right-to-left layout only for the glyphs that point somewhere; the library's
    // own classification, carried across by the generator.
    private val autoMirror = name in GlyphPaths.autoMirrored
    private var ink: ColorFilter? = null

    override val intrinsicSize: Size get() = Size.Unspecified

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        ink = colorFilter
        return true
    }

    override fun DrawScope.onDraw() {
        val mirrored = autoMirror && layoutDirection == LayoutDirection.Rtl
        withTransform({
            if (mirrored) scale(-1f, 1f)
            scale(size.width / Canvas, size.height / Canvas, pivot = Offset.Zero)
        }) { drawPath(path, Color.Black, colorFilter = ink) }
    }
}

/** The side of the square every path is written in, whatever size it is drawn at. */
private const val Canvas = 24f
