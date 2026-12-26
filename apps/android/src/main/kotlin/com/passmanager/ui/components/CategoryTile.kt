package com.passmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.design.monogram
import com.passmanager.domain.item.ItemCategory
import com.passmanager.ui.theme.style
import com.passmanager.ui.theme.tint

/** The brand's logo, else the first letter of the title, else the kind's glyph. Silent: the title is beside it. */
@Composable
fun CategoryTile(
    category: ItemCategory,
    title: String,
    brand: BrandMark? = null,
    modifier: Modifier = Modifier,
    size: Int = Metrics.Size.TILE,
    glyphSize: Int = Metrics.Size.GLYPH_TILE,
    shape: Shape = RoundedCornerShape(Metrics.Radius.TILE.dp),
) {
    val tint = brand?.colour(dark = MaterialTheme.colorScheme.background.luminance() <= 0.5f) ?: category.tint()
    val logo = brand?.vector
    if (logo != null) {
        Box(modifier.tile(size, tint, shape), contentAlignment = Alignment.Center) {
            Icon(logo, contentDescription = null, Modifier.size((glyphSize * LogoShare).dp), tint = tint)
        }
        return
    }
    val letter = monogram(title, Locale.current.language)
    if (letter == null) {
        GlyphTile(category.style.glyph, tint, modifier, size, glyphSize, shape)
        return
    }
    Box(modifier.tile(size, tint, shape), contentAlignment = Alignment.Center) {
        // In dp: the tile does not grow with the text size, so its letter must not.
        val fontSize = with(LocalDensity.current) { glyphSize.dp.toSp() }
        Text(
            letter,
            Modifier.clearAndSetSemantics {},
            color = tint,
            maxLines = 1,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = fontSize,
                lineHeight = fontSize,
                fontWeight = FontWeight.SemiBold,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            ),
        )
    }
}

@Composable
fun GlyphTile(
    glyph: String,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Int = Metrics.Size.TILE,
    glyphSize: Int = Metrics.Size.GLYPH_TILE,
    shape: Shape = RoundedCornerShape(Metrics.Radius.TILE.dp),
) {
    Box(modifier.tile(size, tint, shape), contentAlignment = Alignment.Center) {
        Glyph(glyph, label = null, size = glyphSize, tint = tint)
    }
}

/** Material glyphs leave 2 of 24 units empty at each side, brand logos none: this makes the two look one size. */
private const val LogoShare = 20f / 24f

private fun Modifier.tile(size: Int, tint: Color, shape: Shape): Modifier =
    size(size.dp).background(tint.copy(alpha = Metrics.Alpha.TILE / 100f), shape)
