package com.passmanager.link.qr

/** The kinds of character that hide, reorder or break the text around them. */
private val Disguising = setOf(
    CharCategory.CONTROL,
    CharCategory.FORMAT,
    CharCategory.LINE_SEPARATOR,
    CharCategory.PARAGRAPH_SEPARATOR,
)

/** The kinds that show as an empty box, as half a character, or as nothing certain. */
private val Unsure = setOf(CharCategory.SURROGATE, CharCategory.PRIVATE_USE, CharCategory.UNASSIGNED)

/**
 * Drawn as nothing, though not one of the [Disguising] kinds: what Unicode lists as
 * Default_Ignorable_Code_Point, and the braille blank. Korean as people write it holds none of
 * them; a Hangul filler only stands in for a letter that is missing from a syllable.
 */
private val Blank: Set<Char> =
    "\u034F\u115F\u1160\u17B4\u17B5\u180B\u180C\u180D\u180F\u2065\u2800\u3164\uFFA0".toSet() +
        ('\uFE00'..'\uFE0D') + ('\uFFF0'..'\uFFF8')

/**
 * The first halves of the characters outside the Basic Multilingual Plane that are on the same
 * list: shorthand, music, and the plane of tags. A category cannot see past a half, so a treble
 * clef is refused along with the invisible beam beside it.
 */
private val BlankHalves: Set<Char> = setOf('\uD82F', '\uD834') + ('\uDB40'..'\uDB43')

/**
 * The variation selectors that ask for an emoji's plain or coloured look. They are on the list
 * too and are let through: a heart typed on a phone ends in one, and it changes how that heart
 * looks, not what the name reads as.
 */
private val EmojiLook = '\uFE0E'..'\uFE0F'

/**
 * Whether a name that holds this character can read as something else on the other device's
 * screen. The phone refuses such a computer's name. Narrower than [isUnfitInName] on purpose: a
 * released desktop sends its host name as it is, and an emoji or a letter newer than this
 * phone hides nothing, so a computer named with one still pairs.
 */
internal val Char.isDisguise: Boolean get() = category in Disguising || this in Blank || this in BlankHalves

/** Whether this character shows nothing by itself: a space, or an emoji's look without the emoji. */
internal val Char.isUnseenAlone: Boolean get() = isWhitespace() || this in EmojiLook

/**
 * [isDisguise], or a character that may not show at all. A character outside the Basic
 * Multilingual Plane (an emoji, a tag) is two UTF-16 halves whose category says nothing about
 * it, so it counts as unfit whole.
 */
internal val Char.isUnfitInName: Boolean get() = isDisguise || category in Unsure
