package com.passmanager.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.passmanager.design.CategoryStyle
import com.passmanager.domain.item.CardNumber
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

/**
 * Fixed tokens and not the scheme's roles, because they carry meaning. One per theme: no single tint has
 * the contrast a glyph needs on both tiles.
 */
@Composable
@ReadOnlyComposable
fun ItemCategory.tint(): Color = Color(style.tint(dark = MaterialTheme.colorScheme.background.luminance() <= 0.5f))

/** Never a secret: the list is on display. An entry with nothing to add is named by its kind. */
fun VaultItem.listSubtitle(): String = when (val p = payload) {
    is ItemPayload.Login -> p.username.ifEmpty { p.address }
    is ItemPayload.Card -> cardSubtitle(CardNumber.closedView(p.cardNumber)).ifEmpty { p.cardholderName }
    is ItemPayload.Bank -> p.bankName.takeUnless { p.isNamedByItsBank() }.orEmpty()
    is ItemPayload.Identity -> "${p.firstName.trim()} ${p.lastName.trim()}".trim()
        .takeUnless { it.equals(p.title.trim(), ignoreCase = true) }.orEmpty()
        .ifEmpty { p.email }
    is ItemPayload.Note -> ""
}.ifEmpty { category.label }

fun ItemPayload.Bank.isNamedByItsBank(): Boolean = bankName.trim().equals(title.trim(), ignoreCase = true)

/** Takes [CardNumber.closedView] (first digit, dots, last four), so that the number never becomes text. */
internal fun cardSubtitle(closed: String): String {
    if (closed.length < 5) return ""
    val brand = when (val name = CardNumber.brand(closed)) {
        "CARD" -> "Card"
        "AMEX" -> "Amex"
        "TROY" -> "Troy"
        else -> name.lowercase().replaceFirstChar { it.uppercase() }
    }
    return "$brand \u2022\u2022\u2022\u2022 ${closed.takeLast(4)}"
}
