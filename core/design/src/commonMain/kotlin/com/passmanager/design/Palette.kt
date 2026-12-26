package com.passmanager.design

/** Colour tokens for every app, as opaque ARGB. */
public object Palette {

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

    // `_LIFTED`: for desktop LCD panels, which crush near-black tones that an OLED phone keeps apart. The desktop uses these
    // where they exist.

    public const val DARK_BACKGROUND_LIFTED: Long = 0xFF161719

    public const val DARK_SURFACE_LIFTED: Long = 0xFF1E1F22

    public const val DARK_SURFACE_VARIANT_LIFTED: Long = 0xFF28292D

    public const val DARK_OUTLINE_LIFTED: Long = 0xFF6E727A

    public const val DARK_SURFACE_DIM_LIFTED: Long = 0xFF161719

    public const val DARK_SURFACE_CONTAINER_LOWEST_LIFTED: Long = 0xFF111214

    public const val DARK_SURFACE_CONTAINER_LOW_LIFTED: Long = 0xFF1B1C1F

    public const val DARK_SURFACE_CONTAINER_LIFTED: Long = 0xFF202125

    public const val DARK_SURFACE_CONTAINER_HIGH_LIFTED: Long = 0xFF26272B

    public const val DARK_SURFACE_CONTAINER_HIGHEST_LIFTED: Long = 0xFF2E3034

    // One tint per kind and theme, fixed rather than taken from the scheme. Each must clear 3:1 on its own tile, and no two
    // kinds may look alike; DesignTest checks both.

    public const val LIGHT_CATEGORY_LOGIN_TINT: Long = 0xFF0D9488
    public const val LIGHT_CATEGORY_CARD_TINT: Long = 0xFFB45309
    public const val LIGHT_CATEGORY_NOTE_TINT: Long = 0xFF7C3AED
    public const val LIGHT_CATEGORY_IDENTITY_TINT: Long = 0xFF0284C7
    public const val LIGHT_CATEGORY_BANK_TINT: Long = 0xFF15803D

    public const val DARK_CATEGORY_LOGIN_TINT: Long = 0xFF5EEAD4
    public const val DARK_CATEGORY_CARD_TINT: Long = 0xFFFCD34D
    public const val DARK_CATEGORY_NOTE_TINT: Long = 0xFFC4B5FD
    public const val DARK_CATEGORY_IDENTITY_TINT: Long = 0xFF7DD3FC
    public const val DARK_CATEGORY_BANK_TINT: Long = 0xFF86EFAC

    public const val STRENGTH_FAIR: Long = 0xFFFF8F00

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

    // The off-white canvas reads as grey on LCD, so the desktop brightens it.
    public const val LIGHT_BACKGROUND_LIFTED: Long = 0xFFF9F9FA

    public const val LIGHT_SURFACE_BRIGHT_LIFTED: Long = 0xFFF9F9FA
}
