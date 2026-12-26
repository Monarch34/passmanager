package com.passmanager.design

/**
 * The type scale, in points that every platform understands: a size, a line height and a
 * weight, all in density-independent pixels.
 *
 * The fifteen Material roles, tuned for Inter: large sizes are tightened (Inter is drawn for
 * text and spreads out when it is set big), small ones are left at the face's own spacing. A
 * list title at 30/36 bold reads as a place, a field's value at 16/24 regular reads as data.
 *
 * Weights are the usual numeric ones (400 regular, 500 medium, 600 semi-bold, 700 bold), so a
 * platform can map them to whatever family it bundles. Letter spacing is in hundredths of a
 * point to stay integral: 15 means 0.15.
 */
public object TypeScale {

    public class Style(
        public val sizeSp: Int,
        public val lineHeightSp: Int,
        public val weight: Int,
        /** Hundredths of a point, so 50 is 0.5sp. Negative tightens. */
        public val letterSpacingCentiSp: Int = 0,
    )

    public val displayLarge: Style = Style(57, 64, 700, -114)
    public val displayMedium: Style = Style(45, 52, 700, -90)
    public val displaySmall: Style = Style(36, 44, 700, -54)

    /** The top-level title: "Vault", "PassManager". */
    public val headlineLarge: Style = Style(30, 36, 700, -60)
    public val headlineMedium: Style = Style(26, 32, 600, -40)

    /** The name of the entry being looked at, and the title of a gate (lock, create, pair). */
    public val headlineSmall: Style = Style(22, 28, 600, -26)

    /** A sub-screen's title in its bar. */
    public val titleLarge: Style = Style(20, 26, 600, -20)

    /** A row's title, a sheet's question. */
    public val titleMedium: Style = Style(16, 22, 600, -10)

    /** The name of a group of rows. */
    public val titleSmall: Style = Style(14, 20, 600)

    /** The value of a field, and running text. */
    public val bodyLarge: Style = Style(16, 24, 400, -10)
    public val bodyMedium: Style = Style(14, 20, 400)
    public val bodySmall: Style = Style(12, 16, 400)

    public val labelLarge: Style = Style(14, 20, 500)
    public val labelMedium: Style = Style(12, 16, 500)
    public val labelSmall: Style = Style(11, 16, 500, 20)

    /**
     * Anything that is read character by character: a password, a six-digit code, the check
     * number, a card number, an account number.
     *
     * Always the platform's monospace and never the bundled family, for three reasons that all
     * point the same way. A proportional face makes `l` and `1`, `O` and `0` hard to tell
     * apart, which matters when the value is being typed into another machine. A fixed advance
     * keeps a masked field from resizing as characters arrive. And the platform face is always
     * present, so nothing a font file does can change how a secret reads.
     */
    public val code: Style = Style(16, 24, 400, 50)

    /** The six digits of a pairing code or a check number, drawn to be read across a desk. */
    public val codeLarge: Style = Style(36, 44, 500, 200)

    /**
     * The roles a desktop window reads at a step smaller.
     *
     * A desk screen is read from further away than a phone, but by a reader who chose the
     * scaling for it, and its rows are pointed at rather than pressed. The phone's 16sp body sets
     * a desktop list and form a size larger than every other application beside it. The roles
     * not named here (display, the larger headlines, the large code) keep the phone's values.
     */
    public object Desktop {
        public val headlineMedium: Style = Style(24, 30, 600, -30)
        public val headlineSmall: Style = Style(20, 26, 600, -20)
        public val titleLarge: Style = Style(17, 22, 600, -10)
        public val titleMedium: Style = Style(15, 20, 600, -5)
        public val titleSmall: Style = Style(13, 18, 600)
        public val bodyLarge: Style = Style(14, 20, 400)
        public val bodyMedium: Style = Style(13, 18, 400)
        public val bodySmall: Style = Style(12, 16, 400)
        public val labelLarge: Style = Style(13, 18, 500)
        public val labelMedium: Style = Style(12, 16, 500)
        public val labelSmall: Style = Style(11, 14, 500, 20)
        public val code: Style = Style(14, 20, 400, 50)
    }
}
