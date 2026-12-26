package com.passmanager.items

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.item.ItemCategory
import com.passmanager.ui.components.Glyph
import com.passmanager.ui.theme.PillShape
import com.passmanager.ui.theme.label
import com.passmanager.ui.theme.tint

/** The letters are sized from the circle and not from the text size, which would outgrow it. */
@Composable
internal fun PersonAvatar(initials: String, size: Int, modifier: Modifier = Modifier) {
    val tint = ItemCategory.IDENTITY.tint()
    Box(
        modifier
            .size(size.dp)
            .background(tint.copy(alpha = Metrics.Alpha.TILE / 100f), CircleShape)
            .semantics { contentDescription = ItemCategory.IDENTITY.label },
        contentAlignment = Alignment.Center,
    ) {
        if (initials.isEmpty()) {
            Glyph(Glyphs.PERSON, label = null, size = size / 2, tint = tint)
        } else {
            val letters = with(LocalDensity.current) { (size * InitialsScale).dp.toSp() }
            Text(
                initials,
                color = tint,
                fontSize = letters,
                lineHeight = letters,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

/** Two letters at most: the person's, or the title's one when there is no name. */
internal fun initialsOf(first: String, last: String, title: String): String {
    val named = initialOf(first) + initialOf(last)
    return named.ifEmpty { initialOf(title) }
}

internal fun fullNameOf(first: String, last: String): String = "${first.trim()} ${last.trim()}".trim()

/** The entry's own name, for under the person's when the two differ. */
@Composable
internal fun EntryNameTag(name: String) {
    Row(
        Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, PillShape)
            .padding(horizontal = Metrics.Space.S.dp, vertical = Metrics.Space.XXS.dp),
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(
            Glyphs.LABEL,
            label = null,
            size = Metrics.Size.GLYPH_INLINE,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            name,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val InitialsScale = 0.38f
