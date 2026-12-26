package com.passmanager.domain.item

/**
 * An account number written as an IBAN (ISO 13616): two letters for the country, two check
 * digits, then the country's own account number.
 *
 * Nothing here decides what may be saved. An account number is whatever the bank calls one, and
 * most of the world's are not IBANs.
 */
public object Iban {

    /**
     * [value] in groups of four, as a bank prints an IBAN, from its first four characters on, so
     * that it is grouped while it is typed. Anything else is returned as it is, and so is a number
     * that already has spaces of its own.
     */
    public fun spaced(value: String): String =
        if (startsLikeOne(value) && value.all(::isPlain)) value.chunked(4).joinToString(" ") else value

    /** Whether [value] is an IBAN whose check digits say that a character is wrong or missing. */
    public fun isMistyped(value: String): Boolean {
        val iban = value.filterNot { it.isWhitespace() }
        if (iban.length !in Lengths || !startsLikeOne(iban) || !iban.all(::isPlain)) return false
        // ISO 7064, mod 97: the first four characters go to the end, and a letter counts from A = 10.
        return (iban.drop(4) + iban.take(4)).fold(0) { rest, c ->
            val n = c.digitToInt(36)
            (rest * (if (n < 10) 10 else 100) + n) % 97
        } != 1
    }

    private fun startsLikeOne(value: String) =
        value.length >= 4 && value.take(2).all { it in 'A'..'Z' || it in 'a'..'z' } && value.substring(2, 4).all { it in '0'..'9' }

    private fun isPlain(c: Char) = c in '0'..'9' || c in 'A'..'Z' || c in 'a'..'z'

    /** The shortest and the longest any country has. */
    private val Lengths = 15..34
}
