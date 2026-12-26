package com.passmanager.domain.item

/**
 * Every secret field of this payload, in a fixed order: the line [ItemPayload] draws between
 * what an attacker came for and what a list shows, as a list (ADR-0013).
 *
 * One exhaustive `when` per question, so a new category or a new secret field is a compile
 * error here rather than a field a lock forgets to erase.
 */
public fun ItemPayload.secretFields(): List<SecretText> = when (this) {
    is ItemPayload.Login -> listOf(notes, password)
    is ItemPayload.Card -> listOf(notes, cardNumber, cardCvc)
    is ItemPayload.Bank -> listOf(notes, accountNumber, password) + previousPasswords
    is ItemPayload.Note -> listOf(notes)
    is ItemPayload.Identity -> listOf(notes)
}

/**
 * The secret fields a search looks in: all of them but a card's security code. Three digits
 * match a substring of almost every card and account number in the vault, so including it
 * would return everything for a great many queries.
 */
public fun ItemPayload.searchableSecretFields(): List<SecretText> = when (this) {
    is ItemPayload.Card -> listOf(notes, cardNumber)
    else -> secretFields()
}

/**
 * This payload with each secret field replaced by [transform] of it, and every other field as
 * it was. For the vault body's reader and writer, which move secrets as bytes beside the text
 * rather than through it.
 */
public fun ItemPayload.mapSecretFields(transform: (SecretText) -> SecretText): ItemPayload = when (this) {
    is ItemPayload.Login -> copy(notes = transform(notes), password = transform(password))
    is ItemPayload.Card -> copy(
        notes = transform(notes),
        cardNumber = transform(cardNumber),
        cardCvc = transform(cardCvc),
    )
    is ItemPayload.Bank -> copy(
        notes = transform(notes),
        accountNumber = transform(accountNumber),
        password = transform(password),
        previousPasswords = previousPasswords.map(transform),
    )
    is ItemPayload.Note -> copy(notes = transform(notes))
    is ItemPayload.Identity -> copy(notes = transform(notes))
}
