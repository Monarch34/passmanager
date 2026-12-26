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

/**
 * A person, as a contact list draws one: a circle in the identity's colour with their initials,
 * or the person glyph while there is no name to take them from.
 *
 * The initials follow the name as it is typed, so the form shows who the entry is about before
 * it is saved. The circle is named "Identity" for a screen reader, which is the one thing it
 * says that the text beside it does not.
 *
 * The letters are sized from the circle, not from the reader's text size: they are part of a
 * drawing, and at a large text size letters that grew would no longer fit inside it.
 */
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

/** Two letters at most: the first name's and the last name's, or the title's alone. */
internal fun initialsOf(first: String, last: String, title: String): String {
    val named = initialOf(first) + initialOf(last)
    return named.ifEmpty { initialOf(title) }
}

/** The person's name as it is said: first, then last, either alone, or nothing. */
internal fun fullNameOf(first: String, last: String): String = "${first.trim()} ${last.trim()}".trim()

/**
 * The name the entry goes by in the list, under the person's own name, when the two differ:
 * "Personal" under "Ada Lovelace". Drawn as a tag rather than a line of text, because it is a
 * label the owner gave the entry and not something about the person.
 */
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

// The initials sit in the circle at about the weight of a headline: large enough to be the
// thing seen first, small enough that two wide capitals never touch the edge.
private const val InitialsScale = 0.38f
