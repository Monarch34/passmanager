package com.passmanager.vault

import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.item.searchableSecretFields
import com.passmanager.domain.text.foldForSearch

/**
 * [needle] must already be folded. Secrets are searched too, except a card's security code, each on
 * its own and without becoming text (ADR-0013 §2).
 */
internal fun VaultItem.matchesSearch(needle: String): Boolean =
    plainSearchText().contains(needle) || payload.searchableSecretFields().any { it.matchesFolded(needle) }

private fun VaultItem.plainSearchText(): String = buildString {
    append(payload.title).append(' ')
    appendPlainFields(payload)
}.foldForSearch()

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
        // Its notes are a secret field.
        is ItemPayload.Note -> Unit
    }
}
