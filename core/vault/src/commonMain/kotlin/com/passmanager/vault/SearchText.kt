package com.passmanager.vault

import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.item.searchableSecretFields
import com.passmanager.domain.text.foldForSearch

/**
 * Whether [needle], already folded, is anywhere in this item a search looks.
 *
 * Secrets included: a password, a card number, an account number, a previous password, the
 * notes; not a card's security code (`searchableSecretFields`). What it buys is finding the
 * entry when the only thing you remember is part of the value, and for previous passwords
 * answering "have I used this one before".
 *
 * The plain fields are one folded `String`, as before. Each secret is compared on its own,
 * without becoming text (`SecretText.matchesFolded`, ADR-0013 §2), so a needle no longer
 * matches across the boundary between two fields.
 */
internal fun VaultItem.matchesSearch(needle: String): Boolean =
    plainSearchText().contains(needle) || payload.searchableSecretFields().any { it.matchesFolded(needle) }

private fun VaultItem.plainSearchText(): String = buildString {
    append(payload.title).append(' ')
    appendPlainFields(payload)
}.foldForSearch()

/**
 * The fields of an item that are not secret. Separate from the session so that adding a
 * category means editing one exhaustive `when` that the compiler checks.
 */
private fun StringBuilder.appendPlainFields(payload: ItemPayload) {
    when (payload) {
        is ItemPayload.Login -> {
            append(payload.username).append(' ')
            append(payload.address)
        }
        is ItemPayload.Card -> {
            append(payload.cardholderName).append(' ')
            append(payload.cardExpiry)
        }
        is ItemPayload.Bank -> append(payload.bankName)
        is ItemPayload.Identity -> {
            append(payload.firstName).append(' ')
            append(payload.lastName).append(' ')
            append(payload.email).append(' ')
            append(payload.phone).append(' ')
            append(payload.address).append(' ')
            append(payload.company)
        }
        // A note is its title and its notes; the notes are a secret field.
        is ItemPayload.Note -> Unit
    }
}
