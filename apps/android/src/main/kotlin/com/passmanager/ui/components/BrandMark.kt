package com.passmanager.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/** [vector] is null when the bundle has no logo for the brand. [own] is the colour as the brand publishes it. */
@Immutable
class BrandMark(val vector: ImageVector?, val light: Color, val dark: Color, val own: Long) {
    fun colour(dark: Boolean): Color = if (dark) this.dark else light
}
