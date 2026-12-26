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

/** The order the filter row shows them in, stated rather than left to enum declaration order. */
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

/**
 * The shared look of a kind of entry: its tint, and the glyph on its tile.
 *
 * The one exhaustive `when` in this application. `core/design` keys the table by the string the
 * domain already uses, so it can stay free of every other module; this turns the enum into that
 * key, and a kind added to the model stops compiling here until it is given a look.
 */
val ItemCategory.style: CategoryStyle
    get() = when (this) {
        ItemCategory.LOGIN -> CategoryStyle.LOGIN
        ItemCategory.CARD -> CategoryStyle.CARD
        ItemCategory.NOTE -> CategoryStyle.NOTE
        ItemCategory.IDENTITY -> CategoryStyle.IDENTITY
        ItemCategory.BANK -> CategoryStyle.BANK
    }

/**
 * One colour per kind, so a row reads as a card or a bank before its text is read.
 *
 * Fixed tokens rather than roles from the scheme: these carry meaning, and a palette that
 * re-tinted them would make two kinds of entry look alike. One tint per theme, because a single
 * value cannot clear the contrast a glyph needs on both a near-white and a near-black tile —
 * the 1.x violet measured 2.3:1 on the dark tile it sat on.
 */
@Composable
@ReadOnlyComposable
fun ItemCategory.tint(): Color = Color(style.tint(dark = MaterialTheme.colorScheme.background.luminance() <= 0.5f))

/**
 * The line under an entry's title in the list.
 *
 * Never a secret. This is the screen that is on display in a coffee shop, and the one the
 * recents thumbnail would have captured if `FLAG_SECURE` were not set.
 *
 * An entry with nothing to add to its title is named by its kind, so every row has two lines.
 */
fun VaultItem.listSubtitle(): String = when (val p = payload) {
    is ItemPayload.Login -> p.username.ifEmpty { p.address }
    is ItemPayload.Card -> cardSubtitle(CardNumber.closedView(p.cardNumber)).ifEmpty { p.cardholderName }
    // The bank, unless the entry is already called by it, as an identity is by its person.
    is ItemPayload.Bank -> p.bankName.takeUnless { p.isNamedByItsBank() }.orEmpty()
    // Who it is, as a contact list says it. When there is no name, or the entry is already called
    // by it (an identity saved without a name of its own, R-FLOW-08), the email instead.
    is ItemPayload.Identity -> "${p.firstName.trim()} ${p.lastName.trim()}".trim()
        .takeUnless { it.equals(p.title.trim(), ignoreCase = true) }.orEmpty()
        .ifEmpty { p.email }
    is ItemPayload.Note -> ""
}.ifEmpty { category.label }

/** Whether the title already is the bank's name, so that saying both would say one thing twice. */
fun ItemPayload.Bank.isNamedByItsBank(): Boolean = bankName.trim().equals(title.trim(), ignoreCase = true)

/**
 * A card as a row names it: its network and its last four, which is what anyone looking for a
 * card scans for. Read from the closed view (first digit, dots, last four), so the number never
 * becomes text to say it.
 */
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
