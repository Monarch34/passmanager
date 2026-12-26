package com.passmanager.items

import androidx.compose.runtime.Composable
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem
import com.passmanager.ui.components.CardTile
import com.passmanager.ui.components.CategoryTile

@Composable
fun EntryTile(item: VaultItem, brands: BrandMarks) {
    val card = item.payload as? ItemPayload.Card
    if (card == null) {
        CategoryTile(item.category, item.payload.title, brands.of(item.id))
    } else {
        CardTile(brands.look(card.colour, CardNumber.closedView(card.cardNumber), brands.of(item.id)))
    }
}
