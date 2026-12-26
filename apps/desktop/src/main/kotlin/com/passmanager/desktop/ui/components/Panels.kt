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

/** The grouped block the whole design is built from: rows that belong together, on one surface. */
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

/** Between two rows of a card, starting where the rows' text starts. */
@Composable
fun PanelRowDivider(inset: Dp = Metrics.Space.M.dp) {
    HorizontalDivider(
        Modifier.padding(start = inset),
        thickness = Metrics.Stroke.HAIRLINE.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/**
 * A row inside a [PanelCard]. Clickable rows answer the pointer with the hand and the state layer,
 * so a row that opens something looks like one before it is pressed.
 */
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

/**
 * A row of a list pane: no card around it, a rounded highlight under the one that is open.
 *
 * A list is the window's index, read top to bottom and pointed at; boxing every row would draw a
 * grid the eye has to look through.
 */
@Composable
fun ListRow(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Open, but not what the keyboard acts on: marked without the colour that says it is. */
    quiet: Boolean = false,
    /** The pointer marks what it is over. */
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
    // Fainter than the mark of a row that is open.
    val over = when {
        focused && !selected -> FocusedRow
        focused || hovered && hover -> HoveredRow
        else -> 0f
    }
    Row(
        modifier
            .fillMaxWidth()
            // Apart, so the one pointed at beside the one that is open does not read as two open.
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

/** A list row's two lines: what it is called and the one thing that tells it from its neighbours. */
@Composable
fun RowText(title: String, subtitle: String?, modifier: Modifier = Modifier, titleColour: Color = Color.Unspecified) {
    Column(modifier) {
        EndedText(title, MaterialTheme.typography.bodyLarge, color = titleColour)
        if (!subtitle.isNullOrEmpty()) {
            EndedText(subtitle, MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** What a setting is called and the app's own sentence about it, which goes on to a second line where a [RowText] ends. */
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

/**
 * The room a list row gives its text: an ordinary name and address fit, and a longer one ends
 * here, not against the row's button.
 */
fun RowScope.listRowText(): Modifier = Modifier.weight(1f).wrapContentWidth(Alignment.Start).widthIn(max = 400.dp)

/** A group's heading, on the line its rows' text starts on. */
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

/** A sentence under a group that says what it means, when the group cannot say it itself. */
@Composable
fun SectionFootnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(horizontal = Metrics.Space.M.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * The strip at the top of a pane: the way back as a glyph, the pane's name, and what acts on it.
 * [title] may be empty when the pane's own hero says what it is.
 */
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
        // The glyph stands on the pane's margin, over what is under it; the button's own edge is further out.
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

/**
 * An outcome worth reading: a failure in the error container with a warning glyph, anything else
 * in the accent's quiet container. Announced when it appears, because it usually answers a click
 * made somewhere else on the screen. As wide as its words unless [modifier] says otherwise; one
 * that stays until it is read is closed with [onDismiss].
 */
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

/** A glyph on a round plate: the mark at the top of a gate and of an empty pane. */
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

/**
 * What a pane says when it has nothing to show, in the middle of the space it has: a glyph, a
 * sentence of what is missing, a sentence of what to do, and the doing when there is one.
 */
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

/**
 * A card, at the size a list row gives it: its colour, its brand and nothing else.
 *
 * The phone draws the same plate from the same two values, because a card the owner recognises
 * by its colour on one screen and by a generic tile on another is two different products. What
 * differs is the size, as it does for every tile here.
 */
@Composable
fun CardPlate(colour: Int, digits: String, size: Int = Metrics.Size.TILE_DESKTOP) {
    // Inside a square of the tile's own size, so a list of mixed kinds still has one straight
    // left edge — the thing the tiles were made uniform for in the first place.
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

/**
 * The leading mark of any row: a card's own plate when it is a card, the kind's tile when not,
 * wearing [brand] when the entry has one.
 */
@Composable
fun ItemTile(item: VaultItem, brand: BrandMark? = null, size: Int = Metrics.Size.TILE_DESKTOP) {
    val card = item.payload as? ItemPayload.Card
    if (card != null) {
        // What a closed card shows, from the field's bytes: a list draws every card, and none
        // of their numbers becomes text for it (ADR-0013).
        CardPlate(card.colour, CardNumber.closedView(card.cardNumber), size)
    } else {
        CategoryTile(item.category, item.payload.title, brand, size)
    }
}

/**
 * The phone's tile at the desktop's size: the entry's [brand] logo when it has one, else the first
 * letter of the title, else the kind's glyph when the title does not start with a letter or digit,
 * both in the brand's colour when only that is known and in the kind's when not. The letter comes
 * from the same rule as the phone's ([monogram]), so one entry wears one letter on both. Every row
 * wears the same tile whatever its kind, so the list's left edge is one straight line.
 *
 * A logo takes the plate in its own colour, chosen per theme to read on that plate (R-ICON-06).
 */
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
            // In dp, like the glyph, and silent: the title beside it is the row's name.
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

/**
 * A logo's share of the glyph's square. Simple Icons fill the whole 24 units where a glyph
 * leaves a margin, so a logo at the glyph's size looks a size larger than its neighbours.
 */
private const val LogoShare = 20f / 24f
