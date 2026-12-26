package com.passmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.ui.theme.ButtonShape

@Composable
fun SearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search the vault",
) {
    val cursor = remember { FocusRequester() }
    // The text is the caller's; only the cursor is kept here.
    val used = LocalUse.current
    var typed by remember { mutableStateOf(query.endedByCursor()) }
    Row(
        modifier
            .fillMaxWidth()
            // A floor, not a height: it has to grow with larger text.
            .heightIn(min = Metrics.Size.FIELD.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, ButtonShape)
            .touchWritesOn(cursor) { typed = query.endedByCursor() }
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(
            Glyphs.SEARCH,
            label = null,
            size = Metrics.Size.GLYPH_INLINE,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BasicTextField(
                value = typed.copy(text = query),
                onValueChange = {
                    used()
                    typed = it
                    if (it.text != query) onQueryChange(it.text)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(cursor)
                    .semantics { contentDescription = placeholder },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = remember { keyboardFor(FieldInput.Search, secret = false) },
            )
        }
        if (query.isNotEmpty()) {
            IconAction(
                Glyphs.CLOSE,
                "Clear the search",
                onClick = { onQueryChange("") },
                size = Metrics.Size.GLYPH_INLINE,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
