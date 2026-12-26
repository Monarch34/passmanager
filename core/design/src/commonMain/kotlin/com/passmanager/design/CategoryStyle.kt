package com.passmanager.design

/** A kind of entry's tint and glyph. [key] is the domain's wire key, so that this module depends on no other. */
public class CategoryStyle internal constructor(
    public val key: String,
    public val lightTint: Long,
    /** Lifted so that a glyph on its own tile clears 3:1 on the dark canvas. */
    public val darkTint: Long,
    /** A name in [Glyphs]. */
    public val glyph: String,
) {
    public fun tint(dark: Boolean): Long = if (dark) darkTint else lightTint

    public companion object {
        public val LOGIN: CategoryStyle = CategoryStyle("login", Palette.LIGHT_CATEGORY_LOGIN_TINT, Palette.DARK_CATEGORY_LOGIN_TINT, Glyphs.KEY)
        public val CARD: CategoryStyle = CategoryStyle("card", Palette.LIGHT_CATEGORY_CARD_TINT, Palette.DARK_CATEGORY_CARD_TINT, Glyphs.CREDIT_CARD)
        public val NOTE: CategoryStyle = CategoryStyle("note", Palette.LIGHT_CATEGORY_NOTE_TINT, Palette.DARK_CATEGORY_NOTE_TINT, Glyphs.NOTE)
        public val IDENTITY: CategoryStyle = CategoryStyle("identity", Palette.LIGHT_CATEGORY_IDENTITY_TINT, Palette.DARK_CATEGORY_IDENTITY_TINT, Glyphs.PERSON)
        public val BANK: CategoryStyle = CategoryStyle("bank", Palette.LIGHT_CATEGORY_BANK_TINT, Palette.DARK_CATEGORY_BANK_TINT, Glyphs.BANK)

        /** In the order a filter row shows them. */
        public val all: List<CategoryStyle> = listOf(LOGIN, CARD, NOTE, IDENTITY, BANK)

        private val byKey = all.associateBy { it.key }

        public fun of(key: String): CategoryStyle? = byKey[key]
    }
}
