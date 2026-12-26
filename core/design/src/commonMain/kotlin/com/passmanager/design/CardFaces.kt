package com.passmanager.design

/**
 * The colours a card can wear.
 *
 * Six, and no picker. A free colour is a colour the owner sets once and never matches, and a
 * card face is read at a glance in a list of other card faces — what it needs is to be
 * *distinct*, not exact. These six are the product's own accents at full strength, which is
 * also why white text sits on every one of them: `DesignTest` holds each to 4.5:1 against
 * white, because the number, the holder's name and the expiry are all drawn in it.
 *
 * The first is also what a card gets when nobody chose, and such a card wears its bank's own
 * colour instead when the bank is known ([ofBank]).
 *
 * The order is part of the format. [ItemPayload.Card.colour] stores an index, so inserting a
 * colour in the middle would repaint every card already saved; new ones go on the end.
 */
public object CardFaces {

    /** Teal — the product's own, and what a card gets when nobody chose. */
    public const val TEAL: Long = 0xFF0F766E

    /** Slate, for the card that should look like a bank issued it. */
    public const val SLATE: Long = 0xFF1E293B

    /** Amber. */
    public const val AMBER: Long = 0xFFB45309

    /** Violet. */
    public const val VIOLET: Long = 0xFF6D28D9

    /** Rose. */
    public const val ROSE: Long = 0xFFBE123C

    /** Deep green. */
    public const val GREEN: Long = 0xFF15803D

    /** In the order they are offered, and the order their indices mean. */
    public val all: List<Long> = listOf(TEAL, SLATE, AMBER, VIOLET, ROSE, GREEN)

    /**
     * The face at [index], or the first one — a vault written by a build with more colours. In
     * place of the first, the colour of [bank] when it is known (R-CARD-06).
     */
    public fun of(index: Int, bank: Long? = null): Long =
        if (index in 1..all.lastIndex) all[index] else bank?.let(::ofBank) ?: all.first()

    /**
     * A bank's colour as a card wears it: darkened, its hue kept, until the ink reads on it. One
     * with next to no light in it is lifted to a black that still has an edge and a shade.
     */
    public fun ofBank(colour: Long): Long {
        var face = colour
        while (contrast(ON_FACE, face) < MIN_INK_CONTRAST) {
            face = argb(channel(face, 16) * DARKEN, channel(face, 8) * DARKEN, channel(face, 0) * DARKEN)
        }
        return if (contrast(ON_FACE, face) > contrast(ON_FACE, BLACK)) BLACK else face
    }

    /** The ink on every face. Fixed, not theme-following: the face itself is the same at night. */
    public const val ON_FACE: Long = 0xFFFFFFFF

    /** The chip on a card too small to draw one's contacts on. */
    public const val CHIP: Long = 0x52FFFFFF

    /** The chip of a card drawn whole: its metal, from light to shade, and the lines between contacts. */
    public const val METAL_LIGHT: Long = 0xFFEBDDB4
    public const val METAL_SHADE: Long = 0xFFC6AC6E
    public const val METAL_LINE: Long = 0x8C6B5A33

    /** The back: the magnetic stripe, lighter than the dark canvas so it is no gap in the card, and the code's strip. */
    public const val STRIPE: Long = 0xFF303136
    public const val SIGNATURE: Long = 0xFFF2F2EE
    public const val ON_SIGNATURE: Long = 0xFF17181B

    /** Mastercard's two discs and where they overlap: the one network that is its colours, not its shape. */
    public const val MASTERCARD_RED: Long = 0xFFEB001B
    public const val MASTERCARD_YELLOW: Long = 0xFFF79E1B
    public const val MASTERCARD_BOTH: Long = 0xFFFF5F00

    private const val BLACK: Long = 0xFF1D1F23
    private const val MIN_INK_CONTRAST = 4.5
    private const val DARKEN = 0.97
}
