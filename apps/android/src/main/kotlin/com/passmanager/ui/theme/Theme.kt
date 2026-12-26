package com.passmanager.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.passmanager.R
import com.passmanager.design.Metrics
import com.passmanager.design.Palette
import com.passmanager.design.TypeScale

/**
 * The phone's theme, built from the tokens the desktop reads as well (ADR-0002).
 *
 * Every role is set, not thirteen of them. Material fills an unset role from its own baseline
 * palette, and those defaults are purple: the add button, every switch and every dialog were
 * drawing in a colour this product does not own, because nobody had named a value for them.
 * An unset role is not a neutral choice; it is somebody else's.
 *
 * Dynamic colour is deliberately not used. A password manager whose category tints and warning
 * states are re-tinted from the wallpaper loses the one thing those colours are for, which is
 * telling one kind of entry from another at a glance.
 */
private fun scheme(dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = color(Palette.DARK_PRIMARY),
        onPrimary = color(Palette.DARK_ON_PRIMARY),
        primaryContainer = color(Palette.DARK_PRIMARY_CONTAINER),
        onPrimaryContainer = color(Palette.DARK_ON_PRIMARY_CONTAINER),
        inversePrimary = color(Palette.LIGHT_PRIMARY),
        secondary = color(Palette.DARK_SECONDARY),
        onSecondary = color(Palette.DARK_ON_SECONDARY),
        secondaryContainer = color(Palette.DARK_SECONDARY_CONTAINER),
        onSecondaryContainer = color(Palette.DARK_ON_SECONDARY_CONTAINER),
        tertiary = color(Palette.DARK_TERTIARY),
        onTertiary = color(Palette.DARK_ON_TERTIARY),
        tertiaryContainer = color(Palette.DARK_TERTIARY_CONTAINER),
        onTertiaryContainer = color(Palette.DARK_ON_TERTIARY_CONTAINER),
        error = color(Palette.DARK_ERROR),
        onError = color(Palette.DARK_ON_ERROR),
        errorContainer = color(Palette.DARK_ERROR_CONTAINER),
        onErrorContainer = color(Palette.DARK_ON_ERROR_CONTAINER),
        background = color(Palette.DARK_BACKGROUND),
        onBackground = color(Palette.DARK_ON_BACKGROUND),
        surface = color(Palette.DARK_SURFACE),
        onSurface = color(Palette.DARK_ON_SURFACE),
        surfaceVariant = color(Palette.DARK_SURFACE_VARIANT),
        onSurfaceVariant = color(Palette.DARK_ON_SURFACE_VARIANT),
        surfaceTint = color(Palette.DARK_PRIMARY),
        inverseSurface = color(Palette.LIGHT_SURFACE),
        inverseOnSurface = color(Palette.LIGHT_ON_SURFACE),
        outline = color(Palette.DARK_OUTLINE),
        outlineVariant = color(Palette.DARK_OUTLINE_VARIANT),
        scrim = Color.Black,
        surfaceBright = color(Palette.DARK_SURFACE_BRIGHT),
        surfaceDim = color(Palette.DARK_SURFACE_DIM),
        surfaceContainer = color(Palette.DARK_SURFACE_CONTAINER),
        surfaceContainerHigh = color(Palette.DARK_SURFACE_CONTAINER_HIGH),
        surfaceContainerHighest = color(Palette.DARK_SURFACE_CONTAINER_HIGHEST),
        surfaceContainerLow = color(Palette.DARK_SURFACE_CONTAINER_LOW),
        surfaceContainerLowest = color(Palette.DARK_SURFACE_CONTAINER_LOWEST),
    )
} else {
    lightColorScheme(
        primary = color(Palette.LIGHT_PRIMARY),
        onPrimary = color(Palette.LIGHT_ON_PRIMARY),
        primaryContainer = color(Palette.LIGHT_PRIMARY_CONTAINER),
        onPrimaryContainer = color(Palette.LIGHT_ON_PRIMARY_CONTAINER),
        inversePrimary = color(Palette.DARK_PRIMARY),
        secondary = color(Palette.LIGHT_SECONDARY),
        onSecondary = color(Palette.LIGHT_ON_SECONDARY),
        secondaryContainer = color(Palette.LIGHT_SECONDARY_CONTAINER),
        onSecondaryContainer = color(Palette.LIGHT_ON_SECONDARY_CONTAINER),
        tertiary = color(Palette.LIGHT_TERTIARY),
        onTertiary = color(Palette.LIGHT_ON_TERTIARY),
        tertiaryContainer = color(Palette.LIGHT_TERTIARY_CONTAINER),
        onTertiaryContainer = color(Palette.LIGHT_ON_TERTIARY_CONTAINER),
        error = color(Palette.LIGHT_ERROR),
        onError = color(Palette.LIGHT_ON_ERROR),
        errorContainer = color(Palette.LIGHT_ERROR_CONTAINER),
        onErrorContainer = color(Palette.LIGHT_ON_ERROR_CONTAINER),
        background = color(Palette.LIGHT_BACKGROUND),
        onBackground = color(Palette.LIGHT_ON_BACKGROUND),
        surface = color(Palette.LIGHT_SURFACE),
        onSurface = color(Palette.LIGHT_ON_SURFACE),
        surfaceVariant = color(Palette.LIGHT_SURFACE_VARIANT),
        onSurfaceVariant = color(Palette.LIGHT_ON_SURFACE_VARIANT),
        surfaceTint = color(Palette.LIGHT_PRIMARY),
        inverseSurface = color(Palette.DARK_SURFACE),
        inverseOnSurface = color(Palette.DARK_ON_SURFACE),
        outline = color(Palette.LIGHT_OUTLINE),
        outlineVariant = color(Palette.LIGHT_OUTLINE_VARIANT),
        scrim = Color.Black,
        surfaceBright = color(Palette.LIGHT_SURFACE_BRIGHT),
        surfaceDim = color(Palette.LIGHT_SURFACE_DIM),
        surfaceContainer = color(Palette.LIGHT_SURFACE_CONTAINER),
        surfaceContainerHigh = color(Palette.LIGHT_SURFACE_CONTAINER_HIGH),
        surfaceContainerHighest = color(Palette.LIGHT_SURFACE_CONTAINER_HIGHEST),
        surfaceContainerLow = color(Palette.LIGHT_SURFACE_CONTAINER_LOW),
        surfaceContainerLowest = color(Palette.LIGHT_SURFACE_CONTAINER_LOWEST),
    )
}

private fun color(argb: Long) = Color(argb)

/**
 * The product's type, bundled.
 *
 * Four static faces rather than a variable font, and four rather than three: Android 12's
 * 'Bold text' setting adds 300 to every weight a screen asks for, so a phone in that mode asks
 * for 700 where this file says 400. With the Bold face present the hierarchy survives it; with
 * only three it collapses onto whichever face is heaviest.
 *
 * Not `FontFamily.Default`: on a Samsung the default family is whatever the owner chose in the
 * system font picker, so the phone would stop matching the pictures this repository reviews.
 * Not a downloadable font either — that is a network request from the lock screen of a password
 * manager. The files are in the package, pinned by sha256, and proven to load by
 * `BundledFilesTest`.
 */
private val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/**
 * The shared type scale, as Material's fifteen roles.
 *
 * A sentence that needs several lines gets lines of about the same length: each filled to its end,
 * the last was often left with one word (R-FLOW-36). Not `bodyLarge`, which is what a field is
 * typed in: there every key would move the words already on the lines above.
 */
private fun typography(): Typography {
    fun style(scale: TypeScale.Style, lines: LineBreak = LineBreak.Heading) = TextStyle(
        fontFamily = Inter,
        fontSize = scale.sizeSp.sp,
        lineHeight = scale.lineHeightSp.sp,
        fontWeight = FontWeight(scale.weight),
        letterSpacing = (scale.letterSpacingCentiSp / 100f).sp,
        lineBreak = lines,
    )
    return Typography(
        displayLarge = style(TypeScale.displayLarge),
        displayMedium = style(TypeScale.displayMedium),
        displaySmall = style(TypeScale.displaySmall),
        headlineLarge = style(TypeScale.headlineLarge),
        headlineMedium = style(TypeScale.headlineMedium),
        headlineSmall = style(TypeScale.headlineSmall),
        titleLarge = style(TypeScale.titleLarge),
        titleMedium = style(TypeScale.titleMedium),
        titleSmall = style(TypeScale.titleSmall),
        bodyLarge = style(TypeScale.bodyLarge, LineBreak.Simple),
        bodyMedium = style(TypeScale.bodyMedium),
        bodySmall = style(TypeScale.bodySmall),
        labelLarge = style(TypeScale.labelLarge),
        labelMedium = style(TypeScale.labelMedium),
        labelSmall = style(TypeScale.labelSmall),
    )
}

/**
 * Anything read character by character — a password, a code, a card number — in the platform's
 * monospace, whatever family the rest of the screen uses.
 *
 * A proportional face makes `l` and `1` hard to tell apart, which matters when the value is
 * being typed into another machine; a fixed advance also keeps a masked field from resizing as
 * characters arrive.
 */
val CodeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = TypeScale.code.sizeSp.sp,
    lineHeight = TypeScale.code.lineHeightSp.sp,
    letterSpacing = (TypeScale.code.letterSpacingCentiSp / 100f).sp,
    // Left to right whatever the phone's language is. A code, a card number or a SAS is a
    // sequence to be copied character by character; under a right-to-left locale the bidi
    // algorithm would reorder the runs on screen and the owner would read out a different
    // number from the one the desktop is waiting for.
    textDirection = TextDirection.Ltr,
)

/** What keeps a secret back in the field it is typed in, one for each character. */
const val HiddenMark = '●'

/**
 * A row of [HiddenMark]s, each as large as a dot that keeps a secret back on its entry's page
 * ([Metrics.Mask]); the platform's monospace draws a bullet half that size.
 */
val HiddenStyle = CodeStyle.copy(
    fontFamily = Inter,
    fontSize = 10.7.sp,
    lineHeight = 16.sp,
    letterSpacing = 2.5.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** [CodeStyle] at the size a pairing code is read across a desk. */
val CodeLargeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = TypeScale.codeLarge.sizeSp.sp,
    lineHeight = TypeScale.codeLarge.lineHeightSp.sp,
    fontWeight = FontWeight(TypeScale.codeLarge.weight),
    letterSpacing = (TypeScale.codeLarge.letterSpacingCentiSp / 100f).sp,
    textDirection = TextDirection.Ltr,
)

/**
 * This style as it is drawn at the default text size, whatever size the reader has chosen.
 *
 * Only for letters that are part of a small drawing of fixed size: the type on a file's tile, the
 * brand on a card plate. The drawing keeps its size when the text grows, so letters that grew with
 * it would break onto a second line or be cut off at its edge. The row beside the drawing carries
 * what a reader needs at the reader's own size: the file's name, the card's title and last four.
 */
@Composable
fun TextStyle.atDrawingSize(): TextStyle {
    val density = LocalDensity.current
    return copy(
        fontSize = density.unscaled(fontSize),
        lineHeight = density.unscaled(lineHeight),
        letterSpacing = density.unscaled(letterSpacing),
    )
}

/** [size] in sp that draws as many dp as it has sp at the default text size; anything else as it is. */
private fun Density.unscaled(size: TextUnit): TextUnit = if (size.isSp) size.value.dp.toSp() else size

@Composable
fun PassManagerTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // Nothing here touches the window. `enableEdgeToEdge()` in the activity already fits the
    // system bars and picks contrasting icons from the same system dark-mode setting this
    // composable reads.
    MaterialTheme(
        colorScheme = scheme(dark),
        typography = typography(),
        shapes = shapes,
        content = content,
    )
}

// ── The shapes the design names directly ────────────────────────────────────
// Material's shape roles exist so a component library can style itself. These are the sizes the
// design speaks in, and a screen that wants "the card radius" should say so rather than reach
// for whichever Material role happens to equal it today. Both come from one token set.

/** The grouped block every screen builds its content out of. */
val CardShape = RoundedCornerShape(Metrics.Radius.CARD.dp)

/** Tighter than a card, so a field inside one still reads as a field. */
val FieldShape = RoundedCornerShape(Metrics.Radius.FIELD.dp)

/** Anything whose ends are fully round: a badge, a dot, a circular action. */
val PillShape = RoundedCornerShape(Metrics.Radius.PILL.dp)

/** A button, and the search field: as round as a field, so a form reads as one block. */
val ButtonShape = RoundedCornerShape(Metrics.Radius.BUTTON.dp)

/** Category filter chips — square-ish, so they do not compete with the pill buttons. */
val ChipShape = RoundedCornerShape(Metrics.Radius.CHIP.dp)

/** The tile that carries a kind's glyph, and the larger one at the top of an entry. */
val TileShape = RoundedCornerShape(Metrics.Radius.TILE.dp)
val TileHeroShape = RoundedCornerShape(Metrics.Radius.TILE_HERO.dp)

/** A sheet that rises from the bottom of the window. */
val SheetShape = RoundedCornerShape(topStart = Metrics.Radius.SHEET.dp, topEnd = Metrics.Radius.SHEET.dp)

/** The one raised action. */
val FabShape = RoundedCornerShape(Metrics.Radius.FAB.dp)

/** What Material reaches for when a component is not given a shape of its own. */
private val shapes = Shapes(
    extraSmall = RoundedCornerShape(Metrics.Radius.CHIP.dp),
    small = RoundedCornerShape(Metrics.Radius.FIELD.dp),
    medium = RoundedCornerShape(Metrics.Radius.TILE_HERO.dp),
    large = RoundedCornerShape(Metrics.Radius.CARD.dp),
    extraLarge = RoundedCornerShape(Metrics.Radius.SHEET.dp),
)
