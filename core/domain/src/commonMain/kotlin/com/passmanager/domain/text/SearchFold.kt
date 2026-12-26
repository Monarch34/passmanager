package com.passmanager.domain.text

/**
 * The form a title and a query are both brought to before one is looked for in the other.
 *
 * Two things a plain `lowercase()` gets wrong, both in the alphabet this application's first
 * users type:
 *
 * - **Dotted and dotless i.** `"İ".lowercase()` is `i` followed by a combining dot, so a
 *   title with İ stops matching a query without it. Going through the upper case of each
 *   character first collapses I, İ, ı and i onto one letter.
 * - **Letters a keyboard may not have.** Someone searching from a desktop with a US layout
 *   types `sisli` for Şişli. The Turkish letters and the circumflex vowels are folded onto
 *   their base letter, so either spelling finds the other.
 *
 * An explicit table rather than Unicode decomposition: decomposition is not in the common
 * standard library, and a table says exactly which letters are treated as equal — which is
 * the part a reviewer needs to see.
 *
 * Per character, so the result is never longer than the input and an index into it is an
 * index into the original.
 */
public fun String.foldForSearch(): String = buildString(length) {
    for (c in this@foldForSearch) append(fold(c))
}

/** Folds [length] characters of [chars] in place, as [foldForSearch] folds a `String`. */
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
