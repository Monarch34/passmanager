package com.passmanager.items

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.passmanager.design.Glyphs
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem
import com.passmanager.ui.components.GlyphTile
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PanelRow
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.Sheet
import com.passmanager.ui.components.SheetCancel
import com.passmanager.ui.components.TileRowInset
import com.passmanager.ui.theme.listSubtitle

/** A card or a bank where entries are linked: its tile, its name and its line in the list. */
@Composable
internal fun LinkedRow(
    item: VaultItem,
    brands: BrandMarks,
    onClick: (() -> Unit)? = null,
    /** The banks a card is with now, where it is offered to another. */
    from: List<VaultItem> = emptyList(),
    trailing: @Composable RowScope.() -> Unit = {},
) {
    PanelRow(onClick = onClick) {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        EntryTile(item, brands)
        Column(Modifier.weight(1f)) {
            Text(item.payload.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.listSubtitle(), style = MaterialTheme.typography.bodySmall, color = quiet)
            if (from.isNotEmpty()) {
                Text("Now with " + from.joinToString { it.payload.title }, style = MaterialTheme.typography.bodySmall, color = quiet)
            }
        }
        trailing()
    }
}

/** The way to one more link, where the ones there are end. */
@Composable
internal fun AddRow(text: String, onClick: () -> Unit) {
    PanelRow(onClick = onClick) {
        GlyphTile(Glyphs.ADD, MaterialTheme.colorScheme.primary)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * The [choices] there are to link, one touch each. A card that is with a bank already says which,
 * because picking it takes it from there; [bank] is the one being given to. [onNew] is there where a new card can be made instead.
 */
@Composable
internal fun LinkSheet(
    title: String,
    choices: List<VaultItem>,
    model: ItemsModel,
    bank: ItemId?,
    onPick: (VaultItem) -> Unit,
    onCancel: () -> Unit,
    onNew: (() -> Unit)? = null,
) = Sheet(
    title = title,
    onCancel = onCancel,
    content = {
        PanelCard {
            if (onNew != null) {
                AddRow("New card", onNew)
                if (choices.isNotEmpty()) PanelRowDivider(TileRowInset)
            }
            choices.forEachIndexed { index, choice ->
                LinkedRow(choice, model.brands, onClick = { onPick(choice) }, from = model.items.banksOf(choice.id, but = bank))
                if (index < choices.lastIndex) PanelRowDivider(TileRowInset)
            }
        }
    },
    actions = { SheetCancel(onCancel) },
)

/**
 * The banks that list [card]. The link is on the bank alone, so that making or breaking it cannot
 * leave two halves that disagree; read from the card's side, it is worked out.
 */
internal fun List<VaultItem>.banksOf(card: ItemId, but: ItemId? = null): List<VaultItem> =
    filter { it.id != but && (it.payload as? ItemPayload.Bank)?.cardIds?.contains(card) == true }

/** The cards [bank], which lists [linked], can still be given: first those no other bank has. */
internal fun List<VaultItem>.cardsFor(bank: ItemId, linked: List<ItemId>): List<VaultItem> =
    filter { it.payload is ItemPayload.Card && it.id !in linked }.sortedBy { banksOf(it.id, but = bank).isNotEmpty() }

/**
 * The banks among these that change when [bank] is given [cards], as they are to be saved: a card
 * has one issuer, so it leaves every other. None when [bank] is not here any more, which leaves a
 * card written for it saved and unlinked.
 */
internal fun List<VaultItem>.givenTo(bank: String, cards: Set<ItemId>): List<VaultItem> {
    if (none { it.id.value == bank && it.payload is ItemPayload.Bank }) return emptyList()
    val now = System.currentTimeMillis()
    return mapNotNull { entry ->
        val payload = entry.payload as? ItemPayload.Bank ?: return@mapNotNull null
        val listed = if (entry.id.value == bank) (payload.cardIds + cards).distinct() else payload.cardIds - cards
        if (listed == payload.cardIds) null else entry.edited(payload.copy(cardIds = listed), now)
    }
}
