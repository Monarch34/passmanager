package com.passmanager.pairing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.ui.components.Glyph
import com.passmanager.ui.theme.CardShape

/** Amber only while passwords are sent without asking. */
@Composable
internal fun DesktopBanner(
    sending: Boolean,
    reconnecting: Boolean,
    sent: Int,
    onOpen: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val container = if (sending) colours.tertiaryContainer else colours.surfaceContainerHigh
    val onContainer = if (sending) colours.onTertiaryContainer else colours.onSurface
    val quiet = if (sending) colours.onTertiaryContainer else colours.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(container)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(
            if (reconnecting) Glyphs.REFRESH else Glyphs.DESKTOP,
            label = null,
            size = Metrics.Size.GLYPH_INLINE,
            tint = if (sending || reconnecting) onContainer else colours.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    reconnecting -> "Reconnecting to your computer\u2026"
                    sending -> "Sending without asking"
                    else -> "Computer connected"
                },
                style = MaterialTheme.typography.labelLarge,
                color = onContainer,
            )
            Text(
                if (sent == 0) "Nothing sent yet" else "$sent sent this session",
                style = MaterialTheme.typography.bodySmall,
                color = quiet,
            )
        }
        Glyph(Glyphs.CHEVRON, label = null, size = Metrics.Size.GLYPH_INLINE, tint = quiet)
    }
}
