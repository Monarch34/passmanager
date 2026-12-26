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

/**
 * What an entry looks like before its name is read: its brand's logo when [brand] has one, the
 * first letter of its title when not, and the kind's glyph when the title does not start with a
 * letter or digit either. The letter and the glyph are in the brand's colour when only that is
 * known, else in the kind's.
 *
 * It replaces the 3dp stripe v2 shipped with. The stripe was the same information in a form that
 * needed the legend to be known first; a tile does not. The letter is there because twenty logins
 * under one key glyph look alike, and the eye finds a G before it has read GitHub; the kind stays
 * in the colour, and the detail screen says it as a word.
 *
 * The tile is the tint at [Metrics.Alpha.TILE] and its mark — letter or glyph — is the tint at
 * full strength, which is what keeps one component readable on both a near-white and a near-black
 * surface. `DesignTest` measures the pair on both, blend included.
 *
 * A logo is held to the same pair: [BrandMark] carries a colour per theme that clears 3:1 on
 * the tile it makes (R-ICON-06), so a brand's own colour is used wherever it can be.
 *
 * It says nothing to a screen reader: the title is already in the row's text, and a list of
 * twenty entries that announced each one's first letter before its name would be a list nobody
 * listens to.
 */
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
        // Sized in dp, like the glyph it stands in for: the tile does not grow with the owner's
        // text size, so a letter that did would leave it at twice the font scale.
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
                // Centred on the letter rather than on the line around it, which carries room
                // for descenders a capital does not have.
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            ),
        )
    }
}

/**
 * The same tile for anything that is not an entry — a settings row, an attachment, a section.
 *
 * Kept as one component because the arithmetic that makes it readable is the part worth sharing:
 * the tile is the colour at [Metrics.Alpha.TILE] and the glyph is the colour at full strength,
 * which is the pair that clears 3:1 on a near-white surface and on a near-black one.
 */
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

/**
 * A logo's share of the glyph's box. Material glyphs leave two of their 24 units empty on each
 * side and Simple Icons fill all 24, so at 20/24 of the box a logo's ink is a glyph's size.
 */
private const val LogoShare = 20f / 24f

private fun Modifier.tile(size: Int, tint: Color, shape: Shape): Modifier =
    size(size.dp).background(tint.copy(alpha = Metrics.Alpha.TILE / 100f), shape)
