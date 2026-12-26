package com.passmanager.domain.item

/**
 * What an editor will not save an entry without (R-FLOW-08). The vault does not enforce it: an
 * imported entry that lacks one still opens.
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

    /** [value] as it is typed. */
    public fun isFilledBy(value: CharSequence): Boolean = when (this) {
        CARD_NUMBER -> value.count { it.isDigit() } in CardNumber.MIN_DIGITS..CardNumber.MAX_DIGITS
        CARD_EXPIRY -> CardNumber.isExpiry(value)
        else -> value.isNotBlank()
    }

    public companion object {
        /** In the order the editor shows them. */
        public fun of(category: ItemCategory): List<RequiredField> = when (category) {
            ItemCategory.LOGIN -> listOf(TITLE, PASSWORD)
            ItemCategory.CARD -> listOf(TITLE, CARD_NUMBER, CARD_EXPIRY)
            ItemCategory.NOTE -> listOf(TITLE, NOTE)
            ItemCategory.IDENTITY -> listOf(FIRST_NAME)
            ItemCategory.BANK -> listOf(TITLE, ACCOUNT_NUMBER)
        }
    }
}
