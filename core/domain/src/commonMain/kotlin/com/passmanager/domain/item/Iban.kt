package com.passmanager.domain.item

/** ISO 13616. Only for display and warnings: most of the world's account numbers are not IBANs. */
public object Iban {

    /** Groups of four, also while typing. Anything else, or with spaces already, is returned as it is. */
    public fun spaced(value: String): String =
        if (startsLikeOne(value) && value.all(::isPlain)) value.chunked(4).joinToString(" ") else value

    /** False for anything that is not an IBAN. */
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

    private val Lengths = 15..34
}
