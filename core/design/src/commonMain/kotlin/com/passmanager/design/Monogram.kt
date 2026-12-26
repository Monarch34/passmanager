package com.passmanager.design

/**
 * The letter an entry's tile shows, or null when the title does not start with a letter or digit: an emoji the owner
 * chose is not skipped to find one.
 *
 * [language] is the device's ISO 639 code: the capital of `i` is İ in Turkish and Azerbaijani. `uppercaseChar`, not
 * `uppercase`, which makes two letters of `ß`. Combining marks stay with their letter.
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

private val DottedCapitalI = setOf("tr", "az")

private val CombiningMarks = setOf(
    CharCategory.NON_SPACING_MARK,
    CharCategory.COMBINING_SPACING_MARK,
    CharCategory.ENCLOSING_MARK,
)
