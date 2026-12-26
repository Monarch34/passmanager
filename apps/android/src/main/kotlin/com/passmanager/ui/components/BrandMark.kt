package com.passmanager.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * A brand ready to draw: its logo already a vector and its colour already chosen for each theme,
 * both off the drawing thread. [CategoryTile] only draws it. A brand whose logo the bundle does
 * not carry has no [vector] and lends its colour to the entry's own letter. A bank's card wears
 * [own], the colour as the brand publishes it (`CardFaces.of`).
 */
@Immutable
class BrandMark(val vector: ImageVector?, val light: Color, val dark: Color, val own: Long) {
    fun colour(dark: Boolean): Color = if (dark) this.dark else light
}
