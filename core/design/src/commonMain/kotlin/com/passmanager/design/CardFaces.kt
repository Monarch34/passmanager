package com.passmanager.design

/** The colours a card can have. White text sits on each, so each must clear 4.5:1 against white (`DesignTest`). */
public object CardFaces {

    public const val TEAL: Long = 0xFF0F766E

    public const val SLATE: Long = 0xFF1E293B

    public const val AMBER: Long = 0xFFB45309

    public const val VIOLET: Long = 0xFF6D28D9

    public const val ROSE: Long = 0xFFBE123C

    public const val GREEN: Long = 0xFF15803D

    /** A saved card stores an index into this list: only add at the end. */
    public val all: List<Long> = listOf(TEAL, SLATE, AMBER, VIOLET, ROSE, GREEN)

    /** For 0, no choice: the colour of [bank], or the first when it is unknown. An index from a newer build gets the same. */
    public fun of(index: Int, bank: Long? = null): Long =
        if (index in 1..all.lastIndex) all[index] else bank?.let(::ofBank) ?: all.first()

    /** The bank's colour, darkened until white reads on it; a near-black one is lifted so that the card keeps an edge. */
    public fun ofBank(colour: Long): Long {
        var face = colour
        while (contrast(ON_FACE, face) < MIN_INK_CONTRAST) {
            face = argb(channel(face, 16) * DARKEN, channel(face, 8) * DARKEN, channel(face, 0) * DARKEN)
        }
        return if (contrast(ON_FACE, face) > contrast(ON_FACE, BLACK)) BLACK else face
    }

    /** The same in both themes, as the faces are. */
    public const val ON_FACE: Long = 0xFFFFFFFF

    /** The chip on a card too small to draw its contacts. */
    public const val CHIP: Long = 0x52FFFFFF

    /** The chip of a card drawn whole. */
    public const val METAL_LIGHT: Long = 0xFFEBDDB4
    public const val METAL_SHADE: Long = 0xFFC6AC6E
    public const val METAL_LINE: Long = 0x8C6B5A33

    /** The back: the magnetic stripe, and the strip with the security code. */
    public const val STRIPE: Long = 0xFF303136
    public const val SIGNATURE: Long = 0xFFF2F2EE
    public const val ON_SIGNATURE: Long = 0xFF17181B

    public const val MASTERCARD_RED: Long = 0xFFEB001B
    public const val MASTERCARD_YELLOW: Long = 0xFFF79E1B
    public const val MASTERCARD_BOTH: Long = 0xFFFF5F00

    private const val BLACK: Long = 0xFF1D1F23
    private const val MIN_INK_CONTRAST = 4.5
    private const val DARKEN = 0.97
}
