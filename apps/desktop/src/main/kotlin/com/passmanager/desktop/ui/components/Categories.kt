package com.passmanager.desktop.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.luminance
import com.passmanager.design.CategoryStyle
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem

val CategoryOrder = listOf(
    ItemCategory.LOGIN,
    ItemCategory.CARD,
    ItemCategory.NOTE,
    ItemCategory.IDENTITY,
    ItemCategory.BANK,
)

val ItemCategory.label: String
    get() = when (this) {
        ItemCategory.LOGIN -> "Login"
        ItemCategory.CARD -> "Card"
        ItemCategory.NOTE -> "Note"
        ItemCategory.IDENTITY -> "Identity"
        ItemCategory.BANK -> "Bank"
    }

val ItemCategory.style: CategoryStyle
    get() = when (this) {
        ItemCategory.LOGIN -> CategoryStyle.LOGIN
        ItemCategory.CARD -> CategoryStyle.CARD
        ItemCategory.NOTE -> CategoryStyle.NOTE
        ItemCategory.IDENTITY -> CategoryStyle.IDENTITY
        ItemCategory.BANK -> CategoryStyle.BANK
    }

@Composable
@ReadOnlyComposable
fun ItemCategory.tint(): Color = Color(style.tint(dark = !MaterialTheme.colorScheme.isLight()))

@Composable
@ReadOnlyComposable
private fun ColorScheme.isLight(): Boolean = background.luminance() > 0.5f

/** Never a secret: anyone who walks past can read the list. */
fun VaultItem.listSubtitle(): String = when (val p = payload) {
    is ItemPayload.Login -> p.username.ifEmpty { p.address }
    is ItemPayload.Card -> p.cardholderName
    is ItemPayload.Bank -> p.bankName
    is ItemPayload.Identity -> p.email.ifEmpty { "${p.firstName} ${p.lastName}".trim() }
    is ItemPayload.Note -> ""
}.ifEmpty { category.label }
