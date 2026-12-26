package com.passmanager.domain.item

/** Locking erases exactly these, so a new secret field must be added here (ADR-0013). */
public fun ItemPayload.secretFields(): List<SecretText> = when (this) {
    is ItemPayload.Login -> listOf(notes, password)
    is ItemPayload.Card -> listOf(notes, cardNumber, cardCvc)
    is ItemPayload.Bank -> listOf(notes, accountNumber, password) + previousPasswords
    is ItemPayload.Note -> listOf(notes)
    is ItemPayload.Identity -> listOf(notes)
}

/** Not a card's security code: three digits match inside most card and account numbers. */
public fun ItemPayload.searchableSecretFields(): List<SecretText> = when (this) {
    is ItemPayload.Card -> listOf(notes, cardNumber)
    else -> secretFields()
}

/** Every other field stays as it was. */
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
