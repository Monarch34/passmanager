package com.passmanager.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.passmanager.design.CardFaces
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.design.monogram
import com.passmanager.desktop.ui.theme.CardShape
import com.passmanager.desktop.ui.theme.FieldShape
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem

@Composable
fun PanelCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(Metrics.Stroke.HAIRLINE.dp, MaterialTheme.colorScheme.outlineVariant, CardShape),
        content = content,
    )
}

@Composable
fun PanelRowDivider(inset: Dp = Metrics.Space.M.dp) {
    HorizontalDivider(
        Modifier.padding(start = inset),
        thickness = Metrics.Stroke.HAIRLINE.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
fun PanelRow(
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight.dp)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = Metrics.Space.M.dp, vertical = Metrics.Space.S.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
        content = content,
    )
}

@Composable
fun ListRow(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Open, but the keyboard does not act on it. */
    quiet: Boolean = false,
    hover: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val fill = when {
        !selected -> Color.Transparent
        quiet -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val touch = remember { MutableInteractionSource() }
    val hovered by touch.collectIsHoveredAsState()
    val focused by touch.collectIsFocusedAsState()
    // Fainter than the mark of an open row.
    val over = when {
        focused && !selected -> FocusedRow
        focused || hovered && hover -> HoveredRow
        else -> 0f
    }
    Row(
        modifier
            .fillMaxWidth()
            // A gap, so that an open row and a hovered one beside it do not read as two open rows.
            .padding(horizontal = RowMargin, vertical = Metrics.Stroke.HAIRLINE.dp)
            .clip(ListRowShape)
            .background(fill)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = over))
            .clickable(touch, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .semantics { this.selected = selected }
            .padding(horizontal = PaneMargin - RowMargin, vertical = Metrics.Space.XS.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
        content = content,
    )
}

private const val HoveredRow = 0.1f
private const val FocusedRow = 0.24f

@Composable
fun RowText(title: String, subtitle: String?, modifier: Modifier = Modifier, titleColour: Color = Color.Unspecified) {
    Column(modifier) {
        EndedText(title, MaterialTheme.typography.bodyLarge, color = titleColour)
        if (!subtitle.isNullOrEmpty()) {
            EndedText(subtitle, MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SettingText(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    subtitleStyle: TextStyle = MaterialTheme.typography.bodySmall,
) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(subtitle, style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Ends a long name before it reaches the row's button. */
fun RowScope.listRowText(): Modifier = Modifier.weight(1f).wrapContentWidth(Alignment.Start).widthIn(max = 400.dp)

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = SectionHeaderHeight.dp)
            .padding(start = Metrics.Space.M.dp, top = Metrics.Space.XS.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        action?.invoke()
    }
}

@Composable
fun SectionFootnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(horizontal = Metrics.Space.M.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** [title] may be empty when the pane's content already names it. */
@Composable
fun PaneHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    backGlyph: String = Glyphs.BACK,
    backLabel: String = "Back",
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = PaneHeaderHeight.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
    ) {
        // Lines the glyph, not the button's edge, up with the pane's margin.
        if (onBack != null) IconAction(backGlyph, backLabel, onClick = onBack, Modifier.offset(x = -IconActionInset))
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

/** Announced when it appears, because it usually answers a click made elsewhere. [onDismiss] is for one that stays until closed. */
@Composable
fun StatusBanner(text: String?, isError: Boolean, modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
    if (text == null) return
    val colours = MaterialTheme.colorScheme
    val (fill, ink) = if (isError) colours.errorContainer to colours.onErrorContainer
    else colours.secondaryContainer to colours.onSecondaryContainer
    Row(
        modifier.background(fill, FieldShape).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            Modifier.weight(1f, fill = false).padding(Metrics.Space.S.dp),
            horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
        ) {
            Glyph(
                if (isError) Glyphs.WARNING else Glyphs.INFO,
                label = null,
                size = Metrics.Size.GLYPH_INLINE,
                tint = ink,
                modifier = Modifier.padding(top = 1.dp),
            )
            Text(text, style = MaterialTheme.typography.bodyMedium, color = ink)
        }
        if (onDismiss != null) {
            IconAction(Glyphs.CLOSE, "Dismiss", onDismiss, Modifier.padding(Metrics.Space.XXS.dp), tint = ink)
        }
    }
}

@Composable
fun GlyphPlate(glyph: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(
        modifier
            .size(PlateSize.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(glyph, label = null, size = Metrics.Size.GLYPH, tint = tint)
    }
}

@Composable
fun PanelEmptyState(
    glyph: String,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Box(modifier.fillMaxSize().padding(Metrics.Space.XL.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = EmptyStateWidth.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GlyphPlate(glyph)
            Spacer(Modifier.size(Metrics.Space.M.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.size(Metrics.Space.XXS.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (action != null) {
                Spacer(Modifier.size(Metrics.Space.M.dp))
                action()
            }
        }
    }
}

/** A card at the size of a list tile: its colour and its brand. */
@Composable
fun CardPlate(colour: Int, digits: String, size: Int = Metrics.Size.TILE_DESKTOP) {
    // Inside a square of the tile's size, so that a mixed list keeps a straight left edge.
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .size(width = size.dp, height = (size * 2 / 3).dp)
                .background(Color(CardFaces.of(colour)), RoundedCornerShape(Metrics.Radius.CHIP.dp)),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                Modifier
                    .padding(start = 5.dp, top = 4.dp)
                    .size(width = (size / 4).dp, height = (size / 6).dp)
                    .background(Color(CardFaces.CHIP), RoundedCornerShape(2.dp))
            )
            Text(
                CardNumber.shortBrand(digits),
                Modifier.padding(start = 5.dp, bottom = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color(CardFaces.ON_FACE),
                fontSize = (size / 5).sp,
                lineHeight = (size / 4).sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun ItemTile(item: VaultItem, brand: BrandMark? = null, size: Int = Metrics.Size.TILE_DESKTOP) {
    val card = item.payload as? ItemPayload.Card
    if (card != null) {
        // Read from the field's bytes, so that no card number becomes text just to draw a list (ADR-0013).
        CardPlate(card.colour, CardNumber.closedView(card.cardNumber), size)
    } else {
        CategoryTile(item.category, item.payload.title, brand, size)
    }
}

/** The brand's logo, else the title's first letter, else the kind's glyph. In the brand's colour when it is known. */
@Composable
fun CategoryTile(
    category: ItemCategory,
    title: String,
    brand: BrandMark? = null,
    size: Int = Metrics.Size.TILE_DESKTOP,
) {
    val tint = brand?.colour(dark = MaterialTheme.colorScheme.background.luminance() <= 0.5f) ?: category.tint()
    val logo = brand?.vector
    val letter = monogram(title, Locale.current.language)
    val glyph = if (size >= Metrics.Size.TILE_HERO) Metrics.Size.GLYPH_TILE_HERO else Metrics.Size.GLYPH_TILE_DESKTOP
    Box(
        Modifier
            .size(size.dp)
            .background(tint.copy(alpha = Metrics.Alpha.TILE / 100f), RoundedCornerShape(Metrics.Radius.TILE.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (logo != null) {
            // Silent, like the letter: the title beside it is the row's name.
            Icon(logo, contentDescription = null, Modifier.size((glyph * LogoShare).dp), tint = tint)
        } else if (letter == null) {
            Glyph(category.style.glyph, label = null, size = glyph, tint = tint)
        } else {
            // In dp, like the glyph.
            val fontSize = with(LocalDensity.current) { glyph.dp.toSp() }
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
}

private const val RowHeight = 52
private const val SectionHeaderHeight = 28
private const val PaneHeaderHeight = 56
private const val PlateSize = 56
private const val EmptyStateWidth = 340
internal val ListRowShape = RoundedCornerShape(Metrics.Radius.TILE.dp)

/** Logos fill their whole square and glyphs leave a margin, so a logo is drawn smaller to look the same size. */
private const val LogoShare = 20f / 24f
