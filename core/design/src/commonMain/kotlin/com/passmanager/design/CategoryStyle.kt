package com.passmanager.design

/**
 * What a kind of entry looks like: its tint in each theme, and the glyph on its tile.
 *
 * Keyed by the string the domain and the wire format already use (`"login"`, `"card"`, …)
 * rather than by `ItemCategory`, which keeps this module free of every other module — and lets
 * the iOS application read the same table through the framework without dragging the item model
 * behind it. Each application still maps its own enum to a key in one exhaustive `when`, so a
 * kind added to the model fails to compile until it is given a look.
 */
public class CategoryStyle internal constructor(
    public val key: String,
    /** The tint on a light canvas. */
    public val lightTint: Long,
    /** The same hue, lifted so a glyph on its own tile clears 3:1 on the dark canvas. */
    public val darkTint: Long,
    /**
     * The glyph's name in [Glyphs]. The phone and the desktop draw the path of that name; iOS
     * maps it to the SF Symbol of the same meaning in its own table.
     */
    public val glyph: String,
) {
    public fun tint(dark: Boolean): Long = if (dark) darkTint else lightTint

    public companion object {
        public val LOGIN: CategoryStyle = CategoryStyle("login", Palette.LIGHT_CATEGORY_LOGIN_TINT, Palette.DARK_CATEGORY_LOGIN_TINT, Glyphs.KEY)
        public val CARD: CategoryStyle = CategoryStyle("card", Palette.LIGHT_CATEGORY_CARD_TINT, Palette.DARK_CATEGORY_CARD_TINT, Glyphs.CREDIT_CARD)
        public val NOTE: CategoryStyle = CategoryStyle("note", Palette.LIGHT_CATEGORY_NOTE_TINT, Palette.DARK_CATEGORY_NOTE_TINT, Glyphs.NOTE)
        public val IDENTITY: CategoryStyle = CategoryStyle("identity", Palette.LIGHT_CATEGORY_IDENTITY_TINT, Palette.DARK_CATEGORY_IDENTITY_TINT, Glyphs.PERSON)
        public val BANK: CategoryStyle = CategoryStyle("bank", Palette.LIGHT_CATEGORY_BANK_TINT, Palette.DARK_CATEGORY_BANK_TINT, Glyphs.BANK)

        /** The order a filter row shows them in, stated rather than left to declaration order. */
        public val all: List<CategoryStyle> = listOf(LOGIN, CARD, NOTE, IDENTITY, BANK)

        private val byKey = all.associateBy { it.key }

        /** The style for a key, or null if the key is not one of this product's kinds. */
        public fun of(key: String): CategoryStyle? = byKey[key]
    }
}
