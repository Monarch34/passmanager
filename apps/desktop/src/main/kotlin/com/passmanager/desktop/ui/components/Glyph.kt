package com.passmanager.desktop.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.passmanager.design.GlyphPaths
import com.passmanager.design.Metrics

/**
 * A glyph from the shared vocabulary, drawn from its path data.
 *
 * The phone's counterpart of this file parses the same strings out of the same module, so a key
 * on this screen and a key on that one are the same curves rather than two icon sets that were
 * chosen to look similar. No icon library is on the class path of either application.
 *
 * [label] is not optional by accident: an icon-only control needs a word for anyone who is not
 * looking at it. Pass null only for a glyph that repeats something already written beside it.
 */
@Composable
fun Glyph(
    name: String,
    label: String?,
    modifier: Modifier = Modifier,
    size: Int = Metrics.Size.GLYPH,
    tint: Color = LocalContentColor.current,
) {
    val vector = rememberGlyph(name, size)
    Icon(vector, contentDescription = label, modifier.size(size.dp), tint = tint)
}

@Composable
private fun rememberGlyph(name: String, size: Int): ImageVector = remember(name, size) {
    val data = requireNotNull(GlyphPaths.of(name)) { "no glyph named \"$name\"" }
    ImageVector.Builder(
        name = name,
        defaultWidth = size.dp,
        defaultHeight = size.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = name in GlyphPaths.autoMirrored,
    ).addPath(
        pathData = PathParser().parsePathString(data).toNodes(),
        fill = SolidColor(Color.Black),
    ).build()
}
