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
 * value cannot clear the contrast a glyph needs on both a near-white and a near-black tile.
 */
@Composable
@ReadOnlyComposable
fun ItemCategory.tint(): Color = Color(style.tint(dark = !MaterialTheme.colorScheme.isLight()))

/** True when the scheme in force is the light one; its background is what says so. */
@Composable
@ReadOnlyComposable
private fun ColorScheme.isLight(): Boolean = background.luminance() > 0.5f

/**
 * The line under an entry's title in the list. Never a secret: this is the screen that is on
 * display when someone walks past the desk. An entry with nothing to add is named by its kind.
 */
fun VaultItem.listSubtitle(): String = when (val p = payload) {
    is ItemPayload.Login -> p.username.ifEmpty { p.address }
    is ItemPayload.Card -> p.cardholderName
    is ItemPayload.Bank -> p.bankName
    is ItemPayload.Identity -> p.email.ifEmpty { "${p.firstName} ${p.lastName}".trim() }
    is ItemPayload.Note -> ""
}.ifEmpty { category.label }
