package com.passmanager.design

/**
 * The letter an entry's tile shows: the first letter or digit of its title, as a capital.
 *
 * Null when the title starts with anything else — an emoji, a symbol, nothing at all. Whoever
 * named an entry `🏦 Ziraat` chose that mark, and a tile that skipped past it to a letter would be
 * inventing one; the kind's glyph says less, but nothing false. A letter outside the basic plane
 * is two `Char`s, neither of them a letter, and gets the glyph for the same price.
 *
 * [language] is the device's ISO 639 code, such as `"tr"`. It decides one letter: `i`, whose
 * capital is İ in Turkish and Azerbaijani and I everywhere else. A phone set to Turkish that
 * showed I for `istanbul` would misspell its owner's word, and common Kotlin's `uppercase` knows
 * no language, so each platform passes its own.
 *
 * One `Char` in, one out (`uppercaseChar`, not `uppercase`): `ß` would otherwise become `SS`, two
 * letters on a tile that has room for one. Combining marks typed after the letter stay with it —
 * `e` and U+0301 are one letter, é, and a tile that dropped the accent would show another.
 */
public fun monogram(title: String, language: String): String? {
    val start = title.indexOfFirst { !it.isWhitespace() }
    if (start < 0 || !title[start].isLetterOrDigit()) return null
    var end = start + 1
    while (end < title.length && title[end].category in CombiningMarks) end++
    val letter = title[start]
    val capital = if (letter == 'i' && language in DottedCapitalI) 'İ' else letter.uppercaseChar()
    return capital + title.substring(start + 1, end)
}

/** The languages whose capital of `i` keeps its dot. */
private val DottedCapitalI = setOf("tr", "az")

private val CombiningMarks = setOf(
    CharCategory.NON_SPACING_MARK,
    CharCategory.COMBINING_SPACING_MARK,
    CharCategory.ENCLOSING_MARK,
)
