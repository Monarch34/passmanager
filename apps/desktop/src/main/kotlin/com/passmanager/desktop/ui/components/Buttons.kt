package com.passmanager.desktop.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.theme.ButtonShape
import com.passmanager.desktop.ui.theme.ChipShape
import com.passmanager.desktop.ui.theme.FieldShape

/**
 * Three weights of button, and only three: the one thing a pane is for, what sits beside it, and
 * what is merely available. Every one is as tall as a field, so a form does not step at its end,
 * and every one shows the hand over it, because on a desk the pointer is how a control says it
 * is one.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glyph: String? = null,
    destructive: Boolean = false,
    /** What is under way since it was pressed; it takes no press meanwhile. */
    busy: String? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = Metrics.Size.FIELD_DESKTOP.dp).pointerHoverIcon(PointerIcon.Hand),
        enabled = enabled && busy == null,
        shape = ButtonShape,
        colors = if (destructive) {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            )
        } else if (busy != null) {
            // Grey is for a button that can't be used; this one is there to be read (R-ACCESS-11).
            ButtonDefaults.buttonColors(
                disabledContainerColor = MaterialTheme.colorScheme.primary,
                disabledContentColor = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            ButtonDefaults.buttonColors()
        },
        contentPadding = ButtonPadding,
    ) { ButtonLabel(busy ?: text, glyph) }
}

/** Beside or under the primary action: an outline, so it never competes with it. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glyph: String? = null,
    destructive: Boolean = false,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = Metrics.Size.FIELD_DESKTOP.dp).pointerHoverIcon(PointerIcon.Hand),
        enabled = enabled,
        shape = ButtonShape,
        border = BorderStroke(
            Metrics.Stroke.HAIRLINE.dp,
            if (enabled) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant,
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = ButtonPadding,
    ) { ButtonLabel(text, glyph) }
}

/** An action that is available rather than suggested: text in the accent, no container. */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glyph: String? = null,
    destructive: Boolean = false,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = Metrics.Size.FIELD_DESKTOP.dp).pointerHoverIcon(PointerIcon.Hand),
        enabled = enabled,
        shape = ButtonShape,
        colors = ButtonDefaults.textButtonColors(
            contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        ),
        contentPadding = PaddingValues(horizontal = Metrics.Space.S.dp, vertical = Metrics.Space.XS.dp),
    ) { ButtonLabel(text, glyph) }
}

@Composable
private fun ButtonLabel(text: String, glyph: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (glyph != null) {
            Glyph(glyph, label = null, size = Metrics.Size.GLYPH_INLINE)
            Spacer(Modifier.width(Metrics.Space.XS.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

private val ButtonPadding = PaddingValues(horizontal = Metrics.Space.M.dp, vertical = Metrics.Space.XS.dp)

/**
 * A control that is only a glyph, with its word in a tooltip and in its name.
 *
 * The word is required: a glyph is a guess for anyone meeting it for the first time, and the
 * tooltip is where a desk answers that guess. [selected] marks a control whose place is open,
 * such as Settings while the settings are showing. The glyph is drawn in the quiet ink unless
 * [tint] says otherwise: a row of glyphs beside a value must not outweigh the value.
 *
 * TooltipArea is still marked experimental; it is the desktop's only tooltip that needs no
 * Material 3 experimental API as well, and it is used here and in [EndedText], nowhere else.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IconAction(
    glyph: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    tint: Color = Color.Unspecified,
) {
    val colours = MaterialTheme.colorScheme
    val ink = when {
        selected -> colours.onSecondaryContainer
        tint != Color.Unspecified -> tint
        else -> colours.onSurfaceVariant
    }
    TooltipArea(
        tooltip = { Tooltip(label) },
        modifier = modifier,
        delayMillis = TooltipDelayMs,
        tooltipPlacement = TooltipPlacement.ComponentRect(
            anchor = Alignment.BottomCenter,
            alignment = Alignment.BottomCenter,
            offset = DpOffset(0.dp, Metrics.Space.XXS.dp),
        ),
    ) {
        Box(
            Modifier
                .size(IconActionSize.dp)
                .clip(IconActionShape)
                .background(if (selected) colours.secondaryContainer else Color.Transparent)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
                .semantics { this.selected = selected },
            contentAlignment = Alignment.Center,
        ) {
            Glyph(
                glyph,
                label = label,
                size = Metrics.Size.GLYPH_INLINE,
                tint = ink,
                modifier = Modifier.alpha(if (enabled) 1f else Metrics.Alpha.DISABLED / 100f),
            )
        }
    }
}

/** Text that may be cut short, never without a way to read it: the pointer resting on it shows it whole. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EndedText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified, maxLines: Int = 1) {
    var cut by remember { mutableStateOf(false) }
    TooltipArea(
        tooltip = { if (cut) Tooltip(text) },
        delayMillis = TooltipDelayMs,
        tooltipPlacement = TooltipPlacement.ComponentRect(
            anchor = Alignment.BottomStart,
            alignment = Alignment.BottomEnd,
            offset = DpOffset(0.dp, Metrics.Space.XXS.dp),
        ),
    ) {
        Text(
            text, modifier,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { cut = it.hasVisualOverflow },
        )
    }
}

@Composable
private fun Tooltip(text: String) {
    Text(
        text,
        Modifier
            .widthIn(max = 480.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, TooltipShape)
            .border(Metrics.Stroke.HAIRLINE.dp, MaterialTheme.colorScheme.outline, TooltipShape)
            .padding(horizontal = Metrics.Space.XS.dp, vertical = Metrics.Space.XXS.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

internal const val IconActionSize = 36

/** From the edge of such a button to its glyph. */
internal val IconActionInset = ((IconActionSize - Metrics.Size.GLYPH_INLINE) / 2).dp
private const val TooltipDelayMs = 450
private val TooltipShape = RoundedCornerShape(Metrics.Radius.CHIP.dp)
private val IconActionShape = RoundedCornerShape(Metrics.Radius.TILE.dp)

/** One kind of entry in a filter or a picker. Selected is filled; the rest are outlines. */
@Composable
fun CategoryChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Box(
        Modifier
            .heightIn(min = ChipHeight.dp)
            .clip(ChipShape)
            .background(if (selected) colours.secondaryContainer else Color.Transparent)
            .border(
                Metrics.Stroke.HAIRLINE.dp,
                if (selected) colours.secondaryContainer else colours.outlineVariant,
                ChipShape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .semantics { this.selected = selected }
            .padding(horizontal = ChipPadding.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colours.onSecondaryContainer else colours.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * Sized so "All" and the five kinds fit one line of the list pane: measured in Inter at 12sp,
 * the six chips with their gaps come to 323dp of the 328 the pane leaves inside its margins.
 */
private const val ChipHeight = 28
private const val ChipPadding = 10

/** The gap between chips in a row of them. */
const val ChipGap = 6

/**
 * A choice of one from a few, all of them visible: the theme, a timeout, which vault the window
 * shows. A row of chips says the same thing with more ink; a menu hides the answer that is
 * already in force.
 */
@Composable
fun <T> SegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colours = MaterialTheme.colorScheme
    Row(
        modifier
            .background(colours.surfaceContainerHigh, FieldShape)
            .padding(SegmentInset.dp)
            .selectableGroup(),
    ) {
        options.forEach { (value, label) ->
            val chosen = value == selected
            Box(
                Modifier
                    .heightIn(min = (Metrics.Size.FIELD_DESKTOP - 2 * SegmentInset).dp)
                    .clip(SegmentShape)
                    // Filled as every chosen thing here is: a chip, a row, an open Settings. A plain
                    // surface was the lighter step in the light theme and the darker one in the dark.
                    .background(if (chosen) colours.secondaryContainer else Color.Transparent)
                    .selectable(selected = chosen, role = Role.RadioButton, onClick = { onSelect(value) })
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = Metrics.Space.S.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (chosen) colours.onSecondaryContainer else colours.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

private const val SegmentInset = 3
private val SegmentShape = RoundedCornerShape((Metrics.Radius.FIELD - SegmentInset).dp)
