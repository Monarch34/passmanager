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

/** [label] is what a screen reader says; null only for a glyph that repeats a word beside it. */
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

/** Kept for the life of the application: Compose's own painter would draw its bitmap again for every row. */
private val painters = HashMap<String, GlyphPainter>()

private class GlyphPainter(name: String) : Painter() {
    private val path = PathParser().parsePathString(requireNotNull(GlyphPaths.of(name)) { "no glyph named \"$name\"" }).toPath()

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

/** The side of the square every path is written in. */
private const val Canvas = 24f
