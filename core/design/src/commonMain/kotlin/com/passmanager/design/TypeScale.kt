package com.passmanager.design

/** The fifteen Material roles, tuned for Inter. */
public object TypeScale {

    public class Style(
        public val sizeSp: Int,
        public val lineHeightSp: Int,
        public val weight: Int,
        /** Hundredths of an sp: 50 is 0.5sp. */
        public val letterSpacingCentiSp: Int = 0,
    )

    public val displayLarge: Style = Style(57, 64, 700, -114)
    public val displayMedium: Style = Style(45, 52, 700, -90)
    public val displaySmall: Style = Style(36, 44, 700, -54)

    public val headlineLarge: Style = Style(30, 36, 700, -60)
    public val headlineMedium: Style = Style(26, 32, 600, -40)

    public val headlineSmall: Style = Style(22, 28, 600, -26)

    public val titleLarge: Style = Style(20, 26, 600, -20)

    public val titleMedium: Style = Style(16, 22, 600, -10)

    public val titleSmall: Style = Style(14, 20, 600)

    public val bodyLarge: Style = Style(16, 24, 400, -10)
    public val bodyMedium: Style = Style(14, 20, 400)
    public val bodySmall: Style = Style(12, 16, 400)

    public val labelLarge: Style = Style(14, 20, 500)
    public val labelMedium: Style = Style(12, 16, 500)
    public val labelSmall: Style = Style(11, 16, 500, 20)

    /** For values read character by character. Always the platform's monospace, so that `l` and `1`, `O` and `0` stay apart. */
    public val code: Style = Style(16, 24, 400, 50)

    /** A pairing code or a check number. */
    public val codeLarge: Style = Style(36, 44, 500, 200)

    /** The roles a desktop shows a step smaller. Those not named here keep the values above. */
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
