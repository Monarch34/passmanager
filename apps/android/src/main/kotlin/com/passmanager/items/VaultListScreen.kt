package com.passmanager.items

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.ui.components.CategoryChip
import com.passmanager.ui.components.CopyAction
import com.passmanager.ui.components.CopyTarget
import com.passmanager.ui.components.FailureLine
import com.passmanager.ui.components.IconAction
import com.passmanager.ui.components.PanelEmptyState
import com.passmanager.ui.components.PrimaryButton
import com.passmanager.ui.components.SearchPill
import com.passmanager.ui.components.TileRowInset
import com.passmanager.ui.components.dimUnderButtons
import com.passmanager.ui.components.sidesPadding
import com.passmanager.ui.theme.ButtonShape
import com.passmanager.ui.theme.CategoryOrder
import com.passmanager.ui.theme.label
import com.passmanager.ui.theme.listSubtitle
import com.passmanager.ui.theme.style

/**
 * The vault: a bar with the menu, the title and how many entries there are, the desktop link
 * and the lock; search; the kinds to filter by; and the entries.
 *
 * The bar and search stay put, so an entry is looked for from anywhere in the list and what
 * was typed stays in sight while its results are read. The kinds scroll away with the list.
 *
 * Rows are flat on the canvas with a hairline between them rather than a card each: forty
 * cards with air between them is forty boxes, forty rows is a list. Each row is a tile, a name
 * and the one line that tells two similar entries apart.
 */
@Composable
fun VaultListScreen(
    model: ItemsModel,
    list: LazyListState,
    onOpen: (VaultItem) -> Unit,
    onMenu: () -> Unit,
    onLock: () -> Unit = {},
    onDesktop: () -> Unit = {},
    onAdd: (String) -> Unit = {},
    desktop: DesktopSlot = DesktopSlot(),
    selected: ItemId? = null,
) {
    val search = model.search
    val filter = search.kind
    val visible = search.visible
    val gutter = Metrics.Space.GUTTER.dp

    Column(Modifier.fillMaxSize().dimUnderButtons().sidesPadding()) {
        val count = countLine(shown = visible.size, total = model.items.size, narrowed = search.isNarrowed)
        ListBar(count, desktop, onMenu, onDesktop, onLock)
        // Nothing to search or narrow yet: the empty vault says what to do instead.
        if (model.items.isNotEmpty()) {
            SearchPill(
                search.query,
                {
                    search.query = it
                    // The best match is the first row, wherever the list had been scrolled to.
                    list.requestScrollToItem(0)
                },
                Modifier.padding(horizontal = gutter).padding(bottom = Metrics.Space.XS.dp),
            )
        }
        ScrolledDivider(list)
        LazyColumn(
            // Above the keyboard, so the last result can be scrolled into sight while typing.
            Modifier.fillMaxSize().imePadding(),
            state = list,
            // Room under the last row for the raised button and its margins, above whatever the
            // phone navigates with, so nothing is ever hidden behind it.
            contentPadding = PaddingValues(
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
                    (Metrics.Size.FAB + 2 * Metrics.Space.M).dp,
            ),
        ) {
            // First, so that a line that turns up later pushes the entries down in plain sight. The
            // list holds on to its first row, and would tuck anything put above that out of view.
            if (model.items.isNotEmpty()) {
                item(key = "filters") {
                    val chips = rememberLazyListState()
                    LaunchedEffect(filter) { chips.showWhole(CategoryOrder.indexOf(filter) + 1) }
                    // Edge to edge, padded inside: a chip cut by the screen's edge says the row goes
                    // on; a chip cut by the gutter looks like a mistake.
                    LazyRow(
                        Modifier.fillMaxWidth().padding(vertical = Metrics.Space.XXS.dp),
                        state = chips,
                        contentPadding = PaddingValues(horizontal = gutter),
                        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
                    ) {
                        item { CategoryChip("All", filter == null) { search.kind = null } }
                        CategoryOrder.forEach { category ->
                            item {
                                CategoryChip(category.label, filter == category) {
                                    search.kind = if (filter == category) null else category
                                }
                            }
                        }
                    }
                }
            }
            model.failureMessage?.let { failure ->
                item(key = "failure") {
                    FailureLine(
                        failure,
                        onDismiss = model::dismissFailure,
                        modifier = Modifier.padding(horizontal = gutter).padding(top = Metrics.Space.S.dp),
                    )
                }
            }
            if (desktop.live) {
                item(key = "desktop") {
                    Box(Modifier.padding(horizontal = gutter).padding(top = Metrics.Space.S.dp)) { desktop.banner() }
                }
            }
            if (visible.isEmpty()) {
                item(key = "empty") {
                    if (model.items.isEmpty()) {
                        PanelEmptyState(
                            glyph = Glyphs.SHIELD,
                            title = "Your vault is empty",
                            body = "Passwords, cards, notes and IDs you add are kept here, encrypted on this phone.",
                        ) {
                            PrimaryButton(
                                "Add an entry",
                                { onAdd("") },
                                Modifier.widthIn(max = 280.dp),
                                glyph = Glyphs.ADD,
                            )
                        }
                    } else {
                        val sought = search.answered.trim()
                        PanelEmptyState(
                            glyph = if (sought.isNotEmpty()) Glyphs.SEARCH_OFF else filter?.style?.glyph ?: Glyphs.SHIELD,
                            title = if (sought.isNotEmpty()) "No results" else "No ${filter?.label?.lowercase()} entries yet",
                            body = if (sought.isNotEmpty()) {
                                "Nothing in ${filter?.label?.lowercase()?.let { "$it entries" } ?: "the vault"} " +
                                    "matches “$sought”."
                            } else {
                                "The ones you add show up here."
                            },
                        ) {
                            if (search.offersToAdd) {
                                PrimaryButton(
                                    "Add “$sought”",
                                    { onAdd(sought) },
                                    Modifier.widthIn(max = 280.dp),
                                    glyph = Glyphs.ADD,
                                )
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(visible, key = { _, entry -> entry.id.value }) { index, entry ->
                    EntryRow(
                        entry,
                        model.brands,
                        selected = entry.id == selected,
                        selectable = selected != null,
                        clipboard = model.clipboard,
                        onClick = { onOpen(entry) },
                    )
                    if (index < visible.size - 1) {
                        HorizontalDivider(
                            Modifier.padding(start = TileRowInset, end = gutter),
                            thickness = Metrics.Stroke.HAIRLINE.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}

/** "6 entries", or "2 of 6 entries" while a search or a kind narrows the list, as on the desktop. */
private fun countLine(shown: Int, total: Int, narrowed: Boolean): String {
    val noun = if (total == 1) "entry" else "entries"
    return when {
        total == 0 -> "No entries yet"
        narrowed -> "$shown of $total $noun"
        else -> "$total $noun"
    }
}

/** Scrolls only as far as it takes to show all of [index]: a kind chosen while the screen's edge cut it. */
private suspend fun LazyListState.showWhole(index: Int) {
    // The chosen chip grows by its tick, which is laid out by the next frame.
    withFrameNanos {}
    val row = layoutInfo
    val chip = row.visibleItemsInfo.find { it.index == index } ?: return animateScrollToItem(index)
    val past = chip.offset + chip.size - (row.viewportEndOffset - row.afterContentPadding)
    if (chip.offset < 0) animateScrollBy(chip.offset.toFloat()) else if (past > 0) animateScrollBy(past.toFloat())
}

/** The hairline the list passes beneath, drawn once it has scrolled. */
@Composable
private fun ScrolledDivider(list: LazyListState) {
    val scrolled by remember(list) { derivedStateOf { list.canScrollBackward } }
    HorizontalDivider(
        thickness = Metrics.Stroke.HAIRLINE.dp,
        color = if (scrolled) MaterialTheme.colorScheme.outlineVariant else Color.Transparent,
    )
}

/** The bar above the list: the way to everything else, where this is, and the two actions on it. */
@Composable
private fun ListBar(
    count: String,
    desktop: DesktopSlot,
    onMenu: () -> Unit,
    onDesktop: () -> Unit,
    onLock: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(min = 64.dp)
            .padding(Metrics.Space.XXS.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconAction(Glyphs.MENU, "Open the menu", onMenu)
        Column(Modifier.weight(1f).padding(start = Metrics.Space.XS.dp)) {
            Text("Vault", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(
                count,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Box {
            val state = when {
                desktop.connected -> "Computer connected"
                desktop.live -> "Reconnecting to your computer"
                else -> "Connect a computer"
            }
            IconAction(Glyphs.DESKTOP, state, onDesktop)
            if (desktop.connected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 10.dp)
                        .size(10.dp)
                        .background(MaterialTheme.colorScheme.background, CircleShape)
                        .padding(2.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
        }
        IconAction(Glyphs.LOCK, "Lock the vault", onLock)
    }
}

@Composable
private fun EntryRow(
    entry: VaultItem,
    brands: BrandMarks,
    selected: Boolean,
    selectable: Boolean,
    clipboard: CopyTarget,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Metrics.Space.XS.dp)
            .clip(ButtonShape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            // Said only beside an open entry. On a phone nothing is ever selected, and "not
            // selected" read out on every row would be noise.
            .then(if (selectable) Modifier.semantics { this.selected = selected } else Modifier)
            .heightIn(min = 68.dp)
            .padding(horizontal = Metrics.Space.XS.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
    ) {
        EntryTile(entry, brands)
        Column(Modifier.weight(1f)) {
            Text(
                entry.payload.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = MaterialTheme.typography.labelLarge.fontWeight,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = entry.listSubtitle()
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        entry.payload.password()?.let { password ->
            CopyAction("password for ${entry.payload.title}", { password.reveal { it } }, sensitive = true, clipboard)
        }
    }
}

/** The password a row can copy without the entry being opened, for the kinds that have one. */
private fun ItemPayload.password(): SecretText? = when (this) {
    is ItemPayload.Login -> password
    is ItemPayload.Bank -> password
    is ItemPayload.Card, is ItemPayload.Identity, is ItemPayload.Note -> null
}?.takeUnless { it.isEmpty }
