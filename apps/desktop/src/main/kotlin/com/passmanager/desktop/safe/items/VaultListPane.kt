package com.passmanager.desktop.safe.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.components.CategoryChip
import com.passmanager.desktop.ui.components.CategoryOrder
import com.passmanager.desktop.ui.components.ChipGap
import com.passmanager.desktop.ui.components.ItemTile
import com.passmanager.desktop.ui.components.ListRow
import com.passmanager.desktop.ui.components.PaneMargin
import com.passmanager.desktop.ui.components.PanelEmptyState
import com.passmanager.desktop.ui.components.PrimaryButton
import com.passmanager.desktop.ui.components.QuietButton
import com.passmanager.desktop.ui.components.RowText
import com.passmanager.desktop.ui.components.ScrollList
import com.passmanager.desktop.ui.components.SearchField
import com.passmanager.desktop.ui.components.label
import com.passmanager.desktop.ui.components.listRowText
import com.passmanager.desktop.ui.components.listSubtitle
import com.passmanager.domain.item.VaultItem

/**
 * The list: what the safe holds, a way to narrow it, and every entry that is left.
 *
 * On a wide window this is the left pane and stays put while the right one changes; on a
 * narrow one it is the whole screen. Either way it is the same composable, so the two layouts
 * cannot drift. With [explainsEmpty] off, an empty safe draws nothing under the header: the wide
 * pane beside it says so instead.
 */
@Composable
fun VaultListPane(
    model: ItemsModel,
    selectedId: String?,
    onOpen: (VaultItem) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    explainsEmpty: Boolean = true,
) {
    val visible = model.visibleItems
    val listState = rememberLazyListState()

    Column(modifier.fillMaxSize()) {
        Column(
            Modifier.padding(
                start = PaneMargin,
                end = PaneMargin,
                top = Metrics.Space.M.dp,
                bottom = Metrics.Space.S.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Local safe", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Text(
                        count(shown = visible.size, total = model.items.size, narrowed = model.narrowed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PrimaryButton("New entry", onAdd, glyph = Glyphs.ADD)
            }
            // Nothing to search or narrow yet: the empty safe says what to do instead.
            if (model.items.isNotEmpty()) {
                SearchField(model.query, onQueryChange = { model.query = it }, placeholder = "Search the safe")
                // Wrapped, not scrolled: a chip cut off at the pane's edge reads as a bug. At the
                // list pane's width the five kinds and "All" fit on one line.
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ChipGap.dp),
                    verticalArrangement = Arrangement.spacedBy(ChipGap.dp),
                ) {
                    CategoryChip("All", model.kind == null) { model.kind = null }
                    CategoryOrder.forEach { category ->
                        CategoryChip(category.label, model.kind == category) {
                            model.kind = if (model.kind == category) null else category
                        }
                    }
                }
            }
        }

        when {
            model.items.isEmpty() -> if (explainsEmpty) NothingSaved()
            visible.isEmpty() -> PanelEmptyState(
                Glyphs.SEARCH_OFF,
                "Nothing matches",
                "Try a different search or kind of entry.",
                action = { QuietButton("Show everything", model::showAll) },
            )
            else -> ScrollList(listState, Modifier.weight(1f)) {
                items(visible, key = { it.id.value }) { entry ->
                    ListRow(selected = entry.id.value == selectedId, onClick = { onOpen(entry) }) {
                        ItemTile(entry, model.brands.of(entry.id.value))
                        RowText(entry.payload.title, entry.listSubtitle(), listRowText())
                    }
                }
            }
        }
    }
}

/** "6 entries", or "2 of 6 entries" while a search or a kind narrows the list. */
private fun count(shown: Int, total: Int, narrowed: Boolean): String {
    val noun = if (total == 1) "entry" else "entries"
    return when {
        total == 0 -> "No entries yet"
        narrowed -> "$shown of $total $noun"
        else -> "$total $noun"
    }
}

/**
 * The wide layout's right pane while nothing is open. An empty safe is explained here and not in
 * the list beside it: the wide pane has the room, and the message is said once.
 */
@Composable
fun NothingSelectedPane(hasEntries: Boolean) {
    if (hasEntries) {
        PanelEmptyState(Glyphs.KEY, "No entry selected", "Choose an entry from the list to see it here.")
    } else {
        NothingSaved()
    }
}

@Composable
private fun NothingSaved() {
    PanelEmptyState(
        Glyphs.KEY,
        "Nothing saved yet",
        "Add your first entry, or restore a backup in Settings.",
    )
}
