package com.passmanager.design

/**
 * Colour tokens for every application, so the desktop and the phone show one vault in one set of colours.
 *
 * Neutral greys carry the structure and one teal carries meaning: what can be pressed, what is
 * selected, what has focus. A second accent would compete with it, so the secondary roles are
 * a tint of the same teal and the category tints are the only other hues on a screen.
 *
 * The protocol module already holds the code both applications are forced to agree on — the wire
 * format is one such contract, and the palette is another: a phone and a desktop showing the same
 * vault must show it in the same colors. Values are plain ARGB [Long] constants so this module stays
 * dependency-free pure JVM; each UI layer wraps them in its own color type (`Color(...)`).
 */
public object Palette {

    // ── Dark scheme — calm teal on neutral near-black ──

    public const val DARK_PRIMARY: Long = 0xFF45C4B0
    public const val DARK_ON_PRIMARY: Long = 0xFF00201B
    public const val DARK_PRIMARY_CONTAINER: Long = 0xFF123B36
    public const val DARK_ON_PRIMARY_CONTAINER: Long = 0xFFB8F0E6

    public const val DARK_SECONDARY: Long = 0xFFB4B8BE
    public const val DARK_ON_SECONDARY: Long = 0xFF1A1C1E
    public const val DARK_SECONDARY_CONTAINER: Long = 0xFF123B36
    public const val DARK_ON_SECONDARY_CONTAINER: Long = 0xFFB8F0E6

    public const val DARK_TERTIARY: Long = 0xFFFBBF24
    public const val DARK_ON_TERTIARY: Long = 0xFF422006
    public const val DARK_TERTIARY_CONTAINER: Long = 0xFF3A2A0C
    public const val DARK_ON_TERTIARY_CONTAINER: Long = 0xFFFDE68A

    public const val DARK_ERROR: Long = 0xFFF28B82
    public const val DARK_ON_ERROR: Long = 0xFF4A0B0B
    public const val DARK_ERROR_CONTAINER: Long = 0xFF3A1517
    public const val DARK_ON_ERROR_CONTAINER: Long = 0xFFFECACA

    public const val DARK_BACKGROUND: Long = 0xFF0F1011
    public const val DARK_ON_BACKGROUND: Long = 0xFFECEDEE
    public const val DARK_SURFACE: Long = 0xFF17181A
    public const val DARK_ON_SURFACE: Long = 0xFFECEDEE
    public const val DARK_SURFACE_VARIANT: Long = 0xFF222326
    public const val DARK_ON_SURFACE_VARIANT: Long = 0xFF9FA2A8
    public const val DARK_OUTLINE: Long = 0xFF686C73
    public const val DARK_OUTLINE_VARIANT: Long = 0xFF2A2B2E
    public const val DARK_SURFACE_DIM: Long = 0xFF0F1011
    public const val DARK_SURFACE_BRIGHT: Long = 0xFF2A2B2E
    public const val DARK_INVERSE_SURFACE: Long = 0xFFE8ECF2
    public const val DARK_INVERSE_ON_SURFACE: Long = 0xFF1A1B1D
    public const val DARK_INVERSE_PRIMARY: Long = 0xFF0D7A70
    public const val DARK_SURFACE_CONTAINER_LOWEST: Long = 0xFF0A0A0B
    public const val DARK_SURFACE_CONTAINER_LOW: Long = 0xFF141516
    public const val DARK_SURFACE_CONTAINER: Long = 0xFF1A1B1D
    public const val DARK_SURFACE_CONTAINER_HIGH: Long = 0xFF212225
    public const val DARK_SURFACE_CONTAINER_HIGHEST: Long = 0xFF2A2B2F

    // ── Dark scheme, lifted variant — for non-emissive (LCD) desktop displays ──
    //
    // Phone OLED renders near-black as true black, so the tones above separate cleanly there.
    // Desktop LCD panels crush the same tones into one muddy dark, so the desktop theme picks the
    // `_LIFTED` token wherever one exists and falls back to the shared token otherwise. Only the
    // low-luminance surfaces need lifting; accents, text and inverse tones are identical on both.

    /** Lifted from [DARK_BACKGROUND]: the app canvas is the largest crushed area on LCD. */
    public const val DARK_BACKGROUND_LIFTED: Long = 0xFF161719

    /** Lifted from [DARK_SURFACE]: keeps cards readable against the lifted background. */
    public const val DARK_SURFACE_LIFTED: Long = 0xFF1E1F22

    /** Lifted from [DARK_SURFACE_VARIANT]: preserves the surface/variant step after the lift. */
    public const val DARK_SURFACE_VARIANT_LIFTED: Long = 0xFF28292D

    /** Lifted from [DARK_OUTLINE]: hairline borders disappear on LCD at the shared value. */
    public const val DARK_OUTLINE_LIFTED: Long = 0xFF6E727A

    /** Lifted from [DARK_SURFACE_DIM]: tracks [DARK_BACKGROUND_LIFTED], as the shared pair does. */
    public const val DARK_SURFACE_DIM_LIFTED: Long = 0xFF161719

    /** Lifted from [DARK_SURFACE_CONTAINER_LOWEST]: keeps the lowest step above pure black. */
    public const val DARK_SURFACE_CONTAINER_LOWEST_LIFTED: Long = 0xFF111214

    /** Lifted from [DARK_SURFACE_CONTAINER_LOW]: keeps the container ladder evenly spaced. */
    public const val DARK_SURFACE_CONTAINER_LOW_LIFTED: Long = 0xFF1B1C1F

    /** Lifted from [DARK_SURFACE_CONTAINER]: keeps the container ladder evenly spaced. */
    public const val DARK_SURFACE_CONTAINER_LIFTED: Long = 0xFF202125

    /** Lifted from [DARK_SURFACE_CONTAINER_HIGH]: fixes near-black digit boxes on LCD. */
    public const val DARK_SURFACE_CONTAINER_HIGH_LIFTED: Long = 0xFF26272B

    /** Lifted from [DARK_SURFACE_CONTAINER_HIGHEST]: keeps the top step above the `HIGH` lift. */
    public const val DARK_SURFACE_CONTAINER_HIGHEST_LIFTED: Long = 0xFF2E3034

    // ── Semantic category tints, one pair per kind ──
    //
    // A kind's colour is the first thing read on a row, so it is a fixed token rather than a
    // role from the scheme: a palette that re-tinted it would make two kinds look alike.
    //
    // Two values per kind, not one. The 1.x line used a single colour in both themes, and on
    // the dark canvas the darker of them fall below the 3:1 contrast a glyph needs against its
    // own tile — violet measures 2.3:1 and the card brown 2.9:1. The light values are 1.x's
    // own; the dark ones are the same hues lifted until each clears 3:1, which is also what the
    // iOS application already draws.

    public const val LIGHT_CATEGORY_LOGIN_TINT: Long = 0xFF0D9488
    public const val LIGHT_CATEGORY_CARD_TINT: Long = 0xFFB45309
    public const val LIGHT_CATEGORY_NOTE_TINT: Long = 0xFF7C3AED
    public const val LIGHT_CATEGORY_IDENTITY_TINT: Long = 0xFF0284C7
    // A deeper green than 1.x's emerald, which sat 41 points from the login teal and read as
    // the same colour on a light row. The test that measures it is what found this.
    public const val LIGHT_CATEGORY_BANK_TINT: Long = 0xFF15803D

    public const val DARK_CATEGORY_LOGIN_TINT: Long = 0xFF5EEAD4
    public const val DARK_CATEGORY_CARD_TINT: Long = 0xFFFCD34D
    public const val DARK_CATEGORY_NOTE_TINT: Long = 0xFFC4B5FD
    public const val DARK_CATEGORY_IDENTITY_TINT: Long = 0xFF7DD3FC
    public const val DARK_CATEGORY_BANK_TINT: Long = 0xFF86EFAC

    public const val STRENGTH_FAIR: Long = 0xFFFF8F00

    // ── Light scheme — deep teal on neutral off-white ──

    public const val LIGHT_PRIMARY: Long = 0xFF0D6B64
    public const val LIGHT_ON_PRIMARY: Long = 0xFFFFFFFF
    public const val LIGHT_PRIMARY_CONTAINER: Long = 0xFFD7F8F4
    public const val LIGHT_ON_PRIMARY_CONTAINER: Long = 0xFF00302B

    public const val LIGHT_SECONDARY: Long = 0xFF4F535A
    public const val LIGHT_ON_SECONDARY: Long = 0xFFFFFFFF
    public const val LIGHT_SECONDARY_CONTAINER: Long = 0xFFD7F8F4
    public const val LIGHT_ON_SECONDARY_CONTAINER: Long = 0xFF00302B

    public const val LIGHT_TERTIARY: Long = 0xFF9A4409
    public const val LIGHT_ON_TERTIARY: Long = 0xFFFFFFFF
    public const val LIGHT_TERTIARY_CONTAINER: Long = 0xFFFEF3C7
    public const val LIGHT_ON_TERTIARY_CONTAINER: Long = 0xFF422006

    public const val LIGHT_ERROR: Long = 0xFFB42318
    public const val LIGHT_ON_ERROR: Long = 0xFFFFFFFF
    public const val LIGHT_ERROR_CONTAINER: Long = 0xFFFEE2E2
    public const val LIGHT_ON_ERROR_CONTAINER: Long = 0xFF7F1D1D

    public const val LIGHT_BACKGROUND: Long = 0xFFF7F7F8
    public const val LIGHT_ON_BACKGROUND: Long = 0xFF16181B
    public const val LIGHT_SURFACE: Long = 0xFFFFFFFF
    public const val LIGHT_ON_SURFACE: Long = 0xFF16181B
    public const val LIGHT_SURFACE_VARIANT: Long = 0xFFEDEEF0
    public const val LIGHT_ON_SURFACE_VARIANT: Long = 0xFF4F535A
    public const val LIGHT_OUTLINE: Long = 0xFF71757C
    public const val LIGHT_OUTLINE_VARIANT: Long = 0xFFDCDEE2
    public const val LIGHT_SURFACE_DIM: Long = 0xFFDCDDE0
    public const val LIGHT_SURFACE_BRIGHT: Long = 0xFFF7F7F8
    public const val LIGHT_INVERSE_SURFACE: Long = 0xFF1A1E28
    public const val LIGHT_INVERSE_ON_SURFACE: Long = 0xFFEFF1F6
    public const val LIGHT_INVERSE_PRIMARY: Long = 0xFF5EEAD4
    public const val LIGHT_SURFACE_CONTAINER_LOWEST: Long = 0xFFFFFFFF
    public const val LIGHT_SURFACE_CONTAINER_LOW: Long = 0xFFF2F3F5
    public const val LIGHT_SURFACE_CONTAINER: Long = 0xFFECEDEF
    public const val LIGHT_SURFACE_CONTAINER_HIGH: Long = 0xFFE6E7EA
    public const val LIGHT_SURFACE_CONTAINER_HIGHEST: Long = 0xFFDFE0E4

    // ── Light scheme, lifted variant — for non-emissive (LCD) desktop displays ──
    //
    // Same intent as the dark lifts, mirrored: on LCD the off-white canvas reads as grey, so the
    // desktop theme brightens (and slightly cools) it. Only the canvas tones move; paper-white
    // surfaces and the container ladder are identical on both platforms.

    /** Lifted from [LIGHT_BACKGROUND]: a brighter, cooler white so the canvas is not grey on LCD. */
    public const val LIGHT_BACKGROUND_LIFTED: Long = 0xFFF9F9FA

    /** Lifted from [LIGHT_SURFACE_BRIGHT]: tracks [LIGHT_BACKGROUND_LIFTED], as the shared pair does. */
    public const val LIGHT_SURFACE_BRIGHT_LIFTED: Long = 0xFFF9F9FA
}
