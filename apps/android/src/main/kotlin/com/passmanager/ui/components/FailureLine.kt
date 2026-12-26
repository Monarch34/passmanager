package com.passmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.ui.theme.ButtonShape

/**
 * What just failed, said where the owner is looking (R-FLOW-07). It stays until it is closed
 * or the next attempt clears it: a message that faded on a timer could be gone before anyone
 * read it. Drawn as a tinted block with its own close button, so it reads as a notice about
 * the screen rather than as one more line of the form.
 */
@Composable
fun FailureLine(message: String?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    message ?: return
    val colours = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Metrics.Size.TOUCH_TARGET.dp)
            .clip(ButtonShape)
            .background(colours.errorContainer)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 14.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(Glyphs.WARNING, label = null, size = Metrics.Size.GLYPH_INLINE, tint = colours.onErrorContainer)
        Text(
            message,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = colours.onErrorContainer,
        )
        IconAction(
            Glyphs.CLOSE,
            "Dismiss",
            onDismiss,
            size = Metrics.Size.GLYPH_INLINE,
            tint = colours.onErrorContainer,
        )
    }
}
