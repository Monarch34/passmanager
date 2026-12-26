package com.passmanager.link.qr

/** Categories that hide, reorder or break the text around them. */
private val Disguising = setOf(
    CharCategory.CONTROL,
    CharCategory.FORMAT,
    CharCategory.LINE_SEPARATOR,
    CharCategory.PARAGRAPH_SEPARATOR,
)

/** Categories that may show as a box, as half a character, or as nothing. */
private val Unsure = setOf(CharCategory.SURROGATE, CharCategory.PRIVATE_USE, CharCategory.UNASSIGNED)

/** Drawn as nothing but not [Disguising]: Unicode's Default_Ignorable_Code_Point, and the braille blank. */
private val Blank: Set<Char> =
    "\u034F\u115F\u1160\u17B4\u17B5\u180B\u180C\u180D\u180F\u2065\u2800\u3164\uFFA0".toSet() +
        ('\uFE00'..'\uFE0D') + ('\uFFF0'..'\uFFF8')

/** High surrogates of the ignorable characters outside the Basic Multilingual Plane. Refuses some visible ones too. */
private val BlankHalves: Set<Char> = setOf('\uD82F', '\uD834') + ('\uDB40'..'\uDB43')

/** Variation selectors for an emoji's look. Ignorable too, but allowed: a typed heart ends in one. */
private val EmojiLook = '\uFE0E'..'\uFE0F'

/**
 * Whether a name with this character can read as something else on the other screen. Narrower than [isUnfitInName] on
 * purpose: released desktops send their host name unfiltered, and one with an emoji must still pair.
 */
internal val Char.isDisguise: Boolean get() = category in Disguising || this in Blank || this in BlankHalves

/** Shows nothing by itself: a space, or an emoji's look without the emoji. */
internal val Char.isUnseenAlone: Boolean get() = isWhitespace() || this in EmojiLook

/** [isDisguise], or may not show at all. Refuses every character outside the Basic Multilingual Plane. */
internal val Char.isUnfitInName: Boolean get() = isDisguise || category in Unsure
