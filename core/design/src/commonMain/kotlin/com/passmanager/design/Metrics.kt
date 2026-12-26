package com.passmanager.design

/** Sizes, in density-independent pixels. */
public object Metrics {

    /** A hidden value is always the same number of dots: one per character would give its length away. */
    public object Mask {
        public const val DOTS: Int = 8

        public const val DOT: Int = 8

        public const val GAP: Int = 6
    }

    public object Radius {
        public const val CARD: Int = 16

        public const val FIELD: Int = 12

        public const val PILL: Int = 100

        public const val CHIP: Int = 8

        public const val TILE: Int = 10

        public const val TILE_HERO: Int = 14

        public const val SHEET: Int = 24

        public const val FAB: Int = 16

        public const val BUTTON: Int = 12
    }

    public object Space {
        public const val XXS: Int = 4
        public const val XS: Int = 8
        public const val S: Int = 12
        public const val M: Int = 16
        public const val L: Int = 20
        public const val XL: Int = 24
        public const val XXL: Int = 32
        public const val XXXL: Int = 40

        /** From a screen's content to its edge. */
        public const val GUTTER: Int = 16

        /** Between two rows of a list. */
        public const val ROW_GAP: Int = 12
    }

    public object Size {
        /** The least a control may take up, however small it is drawn. */
        public const val TOUCH_TARGET: Int = 48

        public const val TILE: Int = 40

        /** At the top of an entry. */
        public const val TILE_HERO: Int = 48

        public const val TILE_DESKTOP: Int = 36

        public const val GLYPH_TILE: Int = 22

        public const val GLYPH_TILE_DESKTOP: Int = 20
        public const val GLYPH_TILE_HERO: Int = 24

        public const val GLYPH: Int = 24

        /** Beside text, at the size of the text. */
        public const val GLYPH_INLINE: Int = 18

        /** A minimum height, never a fixed one: at a large font size a fixed field would cut its text off. */
        public const val FIELD: Int = 56

        public const val FIELD_MULTILINE: Int = 96

        /** The widest a drawn card gets; its proportions are fixed, so this sets its height too. */
        public const val CARD_FACE_MAX: Int = 400

        /** Buttons in a desktop form take it too. */
        public const val FIELD_DESKTOP: Int = 40

        public const val FAB: Int = 56

        public const val ACTION_CIRCLE: Int = 44

        public const val STRENGTH_BAR: Int = 6

        public const val SLIDER_THUMB: Int = 20
        public const val SLIDER_TRACK: Int = 4

        public const val EMPTY_STATE: Int = 44

        /** On the lock screen; the compact one while the keyboard is up. */
        public const val SHIELD: Int = 112
        public const val SHIELD_COMPACT: Int = 72

        /** Beside a title. */
        public const val SHIELD_INLINE: Int = 32
    }

    public object Stroke {
        public const val HAIRLINE: Int = 1

        /** Must clear 3:1 against the field's background. */
        public const val FIELD: Int = 1

        public const val FOCUS: Int = 2

        public const val CATEGORY_RAIL: Int = 3

        public const val STRENGTH: Int = 4
    }

    /** Opacities, in hundredths. */
    public object Alpha {
        /** A category tile's fill, over the row. */
        public const val TILE: Int = 14

        public const val RAIL: Int = 55

        public const val TRAILING: Int = 45

        public const val DISABLED: Int = 38

        /** The black over a screen behind a sheet. */
        public const val SCRIM: Int = 55
    }

    /**
     * Widths at which the layout changes. Below [MEDIUM] one column fills the window; from there it stops at [CONTENT], and
     * from [EXPANDED] the list and the open entry stand side by side.
     */
    public object Layout {
        public const val MEDIUM: Int = 600
        public const val EXPANDED: Int = 840

        public const val CONTENT: Int = 640

        /** The widest the form of a lock, create or pair screen grows. */
        public const val FORM: Int = 420

        public const val SHEET: Int = 560

        public const val LIST_PANE: Int = 360
    }
}
