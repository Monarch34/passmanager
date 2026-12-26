package com.passmanager.domain.text

/**
 * For comparing a text with a query. I, İ, ı and i become one letter, and Turkish letters and
 * circumflex vowels their base letter, so that a US keyboard finds them.
 *
 * Character by character: an index into the result is an index into the original.
 */
public fun String.foldForSearch(): String = buildString(length) {
    for (c in this@foldForSearch) append(fold(c))
}

/** The same as [foldForSearch]; folds only the first [length] characters. */
internal fun foldForSearchInPlace(chars: CharArray, length: Int) {
    for (i in 0 until length) chars[i] = fold(chars[i])
}

private fun fold(c: Char): Char {
    val lower = c.uppercaseChar().lowercaseChar()
    return when (lower) {
        'ı' -> 'i'
        'ş' -> 's'
        'ğ' -> 'g'
        'ç' -> 'c'
        'ö' -> 'o'
        'ü' -> 'u'
        'â' -> 'a'
        'î' -> 'i'
        'û' -> 'u'
        else -> lower
    }
}
