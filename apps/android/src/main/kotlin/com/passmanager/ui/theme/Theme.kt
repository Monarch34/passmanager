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
 * Every role is set: Material fills an unset one from its own purple palette. No dynamic colour: the
 * wallpaper would re-tint colours that carry meaning.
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
 * Bundled, because `FontFamily.Default` is whatever a Samsung's owner picked and a downloadable font is a
 * network request. Bold is needed: Android's "Bold text" setting adds 300 to every weight.
 */
private val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/**
 * Several lines are made about equally long (R-FLOW-36), except in `bodyLarge`, which fields are typed in:
 * there every key would move the words on the lines above.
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

/** For what is read character by character: a proportional face makes `l` and `1` hard to tell apart. */
val CodeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = TypeScale.code.sizeSp.sp,
    lineHeight = TypeScale.code.lineHeightSp.sp,
    letterSpacing = (TypeScale.code.letterSpacingCentiSp / 100f).sp,
    // Left to right in every language: a right-to-left one would reorder the runs of a code on screen.
    textDirection = TextDirection.Ltr,
)

/** Drawn in place of each character of a hidden secret in a field. */
const val HiddenMark = '●'

/** A row of [HiddenMark]s, each as large as a dot of [Metrics.Mask]. */
val HiddenStyle = CodeStyle.copy(
    fontFamily = Inter,
    fontSize = 10.7.sp,
    lineHeight = 16.sp,
    letterSpacing = 2.5.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

val CodeLargeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = TypeScale.codeLarge.sizeSp.sp,
    lineHeight = TypeScale.codeLarge.lineHeightSp.sp,
    fontWeight = FontWeight(TypeScale.codeLarge.weight),
    letterSpacing = (TypeScale.codeLarge.letterSpacingCentiSp / 100f).sp,
    textDirection = TextDirection.Ltr,
)

/**
 * This style at the default text size, whatever the reader has chosen. Only for letters inside a drawing of
 * fixed size, when what they say is also beside it at the reader's size.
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
    MaterialTheme(
        colorScheme = scheme(dark),
        typography = typography(),
        shapes = shapes,
        content = content,
    )
}

val CardShape = RoundedCornerShape(Metrics.Radius.CARD.dp)

val FieldShape = RoundedCornerShape(Metrics.Radius.FIELD.dp)

val PillShape = RoundedCornerShape(Metrics.Radius.PILL.dp)

val ButtonShape = RoundedCornerShape(Metrics.Radius.BUTTON.dp)

val ChipShape = RoundedCornerShape(Metrics.Radius.CHIP.dp)

val TileShape = RoundedCornerShape(Metrics.Radius.TILE.dp)
val TileHeroShape = RoundedCornerShape(Metrics.Radius.TILE_HERO.dp)

val SheetShape = RoundedCornerShape(topStart = Metrics.Radius.SHEET.dp, topEnd = Metrics.Radius.SHEET.dp)

val FabShape = RoundedCornerShape(Metrics.Radius.FAB.dp)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(Metrics.Radius.CHIP.dp),
    small = RoundedCornerShape(Metrics.Radius.FIELD.dp),
    medium = RoundedCornerShape(Metrics.Radius.TILE_HERO.dp),
    large = RoundedCornerShape(Metrics.Radius.CARD.dp),
    extraLarge = RoundedCornerShape(Metrics.Radius.SHEET.dp),
)
