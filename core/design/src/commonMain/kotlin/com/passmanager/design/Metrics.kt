package com.passmanager.design

/**
 * Sizes, in density-independent pixels.
 *
 * One place for the numbers that decide whether two screens look like the same application:
 * how round a card is, how far its content sits from the edge, how large the thing you tap is.
 * They are plain integers because a shared module must not depend on a UI toolkit's `dp`.
 */
public object Metrics {

    /**
     * How a value that is being kept back is drawn.
     *
     * A constant number of dots, not one per character. A mask that tracks the length publishes
     * the length: anyone glancing at the screen over a shoulder learns how long the password is,
     * which is most of what a guess needs. They are drawn as circles rather than typed as a
     * character, so the shape does not depend on which face is loaded and cannot be reordered by
     * a right-to-left language.
     */
    public object Mask {
        /** Dots shown for any hidden value, however long it is. */
        public const val DOTS: Int = 8

        /** The diameter of one dot. */
        public const val DOT: Int = 8

        /** The gap between two. */
        public const val GAP: Int = 6
    }

    /** Corner radii. */
    public object Radius {
        /** A card, a row, a grouped block. */
        public const val CARD: Int = 16

        /** A text field, a chip's larger sibling, a tile. */
        public const val FIELD: Int = 12

        /** Anything fully rounded: a pill button, a search field, a circular action. */
        public const val PILL: Int = 100

        /** A filter chip. */
        public const val CHIP: Int = 8

        /** The category tile behind a glyph. */
        public const val TILE: Int = 10

        /** The larger tile at the top of an entry. */
        public const val TILE_HERO: Int = 14

        /** A sheet's top corners, and a dialog's. */
        public const val SHEET: Int = 24

        /** The one raised action. */
        public const val FAB: Int = 16

        /**
         * A button, and the search field. Rounded like a field rather than fully round, so a
         * form reads as one block and a button as part of it.
         */
        public const val BUTTON: Int = 12
    }

    /** The spacing ladder. Every gap in the product is one of these. */
    public object Space {
        public const val XXS: Int = 4
        public const val XS: Int = 8
        public const val S: Int = 12
        public const val M: Int = 16
        public const val L: Int = 20
        public const val XL: Int = 24
        public const val XXL: Int = 32
        public const val XXXL: Int = 40

        /** The distance from a screen's content to its edge. */
        public const val GUTTER: Int = 16

        /**
         * Between two rows of a list.
         *
         * Wide enough that each row reads as its own card rather than as a band in a block:
         * the card is what makes a row a thing that can be tapped, and a column of cards with
         * no air between them is a table.
         */
        public const val ROW_GAP: Int = 12
    }

    /** Fixed sizes that carry meaning rather than taste. */
    public object Size {
        /**
         * The smallest thing a finger may be asked to hit. Every control that does something
         * is at least this, whatever its drawn size — a 24dp glyph sits in a 48dp target.
         */
        public const val TOUCH_TARGET: Int = 48

        /** The tile on a list row. */
        public const val TILE: Int = 40

        /** The tile at the top of an entry. */
        public const val TILE_HERO: Int = 48

        /** The same tile on a desk: as tall as a row's two lines of text, so the two read as one. */
        public const val TILE_DESKTOP: Int = 36

        /** A glyph inside a row tile, and inside a hero tile. */
        public const val GLYPH_TILE: Int = 22

        /** The glyph on [TILE_DESKTOP]. */
        public const val GLYPH_TILE_DESKTOP: Int = 20
        public const val GLYPH_TILE_HERO: Int = 24

        /** A glyph standing on its own: in a button, in a field, in a header. */
        public const val GLYPH: Int = 24

        /** A glyph beside text, at the size of the text. */
        public const val GLYPH_INLINE: Int = 18

        /**
         * One line to type into, and everything that has to line up with it: a search bar, a
         * button under a form, a sheet's two answers.
         *
         * It is a floor, never a fixed height. A field pinned to 56 at twice the system font
         * size is a field with its text cut off, which is the one thing a size is not allowed
         * to do.
         */
        public const val FIELD: Int = 56

        /** A field for prose — notes — which is asked for several lines before anything is typed. */
        public const val FIELD_MULTILINE: Int = 96

        /**
         * The widest a drawn card gets. It is drawn in a real card's proportions, so the width
         * sets the height too. On a phone it is the column, like the panels under it; on a tablet
         * it stops here, where it is still a card and not a panel.
         */
        public const val CARD_FACE_MAX: Int = 400

        /**
         * The same field on a desk, where a pointer is precise and a row is tighter. Buttons
         * beside and under a desktop form take it too, so a form does not step up and down.
         */
        public const val FIELD_DESKTOP: Int = 40

        /** The one raised action. */
        public const val FAB: Int = 56

        /** A circular action in the bottom cluster, beside the raised one. */
        public const val ACTION_CIRCLE: Int = 44

        /** One segment of the four that say how strong a password is. */
        public const val STRENGTH_BAR: Int = 6

        /** The round handle a length is set with, and the thin rule it runs along. */
        public const val SLIDER_THUMB: Int = 20
        public const val SLIDER_TRACK: Int = 4

        /** The glyph on a screen with nothing on it. Large enough to be the thing you see. */
        public const val EMPTY_STATE: Int = 44

        /** The lock screen's shield, and the smaller one used when the keyboard is up. */
        public const val SHIELD: Int = 112
        public const val SHIELD_COMPACT: Int = 72

        /** The shield beside a title. */
        public const val SHIELD_INLINE: Int = 32
    }

    /** Line weights. */
    public object Stroke {
        /** A card's border, a divider. */
        public const val HAIRLINE: Int = 1

        /** A field's border, which has to clear 3:1 against its own background. */
        public const val FIELD: Int = 1

        /** The ring around a focused field. */
        public const val FOCUS: Int = 2

        /** The bar on a row that says what kind of entry it is. */
        public const val CATEGORY_RAIL: Int = 3

        /** One segment of the strength bar. */
        public const val STRENGTH: Int = 4
    }

    /** Opacities, in hundredths, for tints composited over a surface. */
    public object Alpha {
        /** A category tile's fill: its tint at this strength over the row. */
        public const val TILE: Int = 14

        /** The same tint used as a rail or a small inline glyph beside text. */
        public const val RAIL: Int = 55

        /** A chevron, and anything present but not to be read. */
        public const val TRAILING: Int = 45

        /** A control that cannot be used. */
        public const val DISABLED: Int = 38

        /**
         * The black laid over a screen while a sheet asks it a question.
         *
         * Dark enough that the sheet is plainly the only live thing, light enough that what is
         * behind it can still be recognised — a confirmation about an entry is easier to answer
         * with the entry still visible.
         */
        public const val SCRIM: Int = 55
    }

    /**
     * How wide the window is decides how the screen is laid out, not which device it is.
     *
     * Below [MEDIUM] one column fills the width: a phone held upright. From [MEDIUM] the column
     * stops growing at [CONTENT] and is centred, because a line of text or a form stretched
     * across a tablet held sideways is hard to read and harder to fill in. From [EXPANDED]
     * the vault shows its list and the open entry side by side, the list [LIST_PANE] wide.
     */
    public object Layout {
        public const val MEDIUM: Int = 600
        public const val EXPANDED: Int = 840

        /** The widest a single column of cards and fields grows. */
        public const val CONTENT: Int = 640

        /** The widest a gate's form grows: lock, create, pair. */
        public const val FORM: Int = 420

        /** The widest a sheet grows; past it the sheet is centred over the screen it covers. */
        public const val SHEET: Int = 560

        /** The list beside an open entry. */
        public const val LIST_PANE: Int = 360
    }
}
