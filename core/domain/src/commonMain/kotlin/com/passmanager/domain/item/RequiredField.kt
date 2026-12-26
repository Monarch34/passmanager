package com.passmanager.domain.item

/**
 * What an entry of each kind cannot be saved without (R-FLOW-08).
 *
 * The one thing the entry is kept for: a login's password, a card's number and the date it runs
 * out, a note's text, a person's first name, an account's number; and a title, except on an
 * identity, which is given the person's name when it has none ([ItemPayload.Identity.titleOr]).
 * Everything else is optional.
 *
 * A rule of the product rather than of a screen, so every editor asks for the same fields. The
 * vault does not enforce it: an import brings entries in as they were, and an entry that lacks
 * one of these still opens and still shows. It is an editor that will not save one until the
 * gap is filled.
 */
public enum class RequiredField {
    TITLE,
    PASSWORD,
    CARD_NUMBER,
    CARD_EXPIRY,
    NOTE,
    FIRST_NAME,
    ACCOUNT_NUMBER,
    ;

    /**
     * Whether [value], as an editor holds it while it is typed, fills this field.
     *
     * A card's number has to be long enough to be one, and its date a real month: a number
     * stopped halfway or "13/27" is not filled, it is a mistake the owner will meet at a till.
     */
    public fun isFilledBy(value: CharSequence): Boolean = when (this) {
        CARD_NUMBER -> value.count { it.isDigit() } in CardNumber.MIN_DIGITS..CardNumber.MAX_DIGITS
        CARD_EXPIRY -> CardNumber.isExpiry(value)
        else -> value.isNotBlank()
    }

    public companion object {
        /** The fields [category] requires, in the order its editor shows them. */
        public fun of(category: ItemCategory): List<RequiredField> = when (category) {
            ItemCategory.LOGIN -> listOf(TITLE, PASSWORD)
            ItemCategory.CARD -> listOf(TITLE, CARD_NUMBER, CARD_EXPIRY)
            ItemCategory.NOTE -> listOf(TITLE, NOTE)
            ItemCategory.IDENTITY -> listOf(FIRST_NAME)
            ItemCategory.BANK -> listOf(TITLE, ACCOUNT_NUMBER)
        }
    }
}
