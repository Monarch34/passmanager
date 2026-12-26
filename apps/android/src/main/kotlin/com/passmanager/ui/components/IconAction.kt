package com.passmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.ui.theme.ButtonShape

/**
 * A control that is a glyph and a word, where only the glyph is drawn.
 *
 * Text actions were what v2 shipped first — "Copy", "Show", "Edit", "Settings", one after
 * another — and they have a fault that is invisible at the default font size: they grow. Set the
 * system font to 130 % and a header of three words no longer fits the width of a phone. A glyph
 * does not grow, and its target does not shrink: [Metrics.Size.TOUCH_TARGET] is the floor here
 * whatever the glyph's own size is.
 *
 * [label] is the word that was not drawn. It is what a screen reader says, and it is required,
 * because an icon-only control with nothing to announce is a button that only sighted people
 * have. Write it as an instruction — "Copy password", not "Copy button".
 */
@Composable
fun IconAction(
    glyph: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Int = Metrics.Size.GLYPH,
    tint: Color = LocalContentColor.current,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.sizeIn(
            minWidth = Metrics.Size.TOUCH_TARGET.dp,
            minHeight = Metrics.Size.TOUCH_TARGET.dp,
        ),
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = tint,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = Metrics.Alpha.DISABLED / 100f),
        ),
    ) {
        // The label rides on the glyph rather than on the button: IconButton merges the
        // semantics of what it contains, so this is what a screen reader announces for the
        // control as a whole.
        Glyph(glyph, label = label, modifier = Modifier.size(size.dp), size = size)
    }
}

/**
 * A round button with its word under it, for the few actions of one thing drawn above them. The
 * word is what is seen and [label] what a screen reader says, which has no picture to go by.
 */
@Composable
fun RoundAction(glyph: String, text: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(ButtonShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(Metrics.Size.TOUCH_TARGET.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(glyph, label = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
