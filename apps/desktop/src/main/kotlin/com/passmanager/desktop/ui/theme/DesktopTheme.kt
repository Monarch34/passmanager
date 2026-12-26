package com.passmanager.desktop.ui.theme

import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDirection
import com.passmanager.design.Bundled
import com.passmanager.design.Metrics
import com.passmanager.design.Palette
import com.passmanager.design.TypeScale

// `_LIFTED` where the palette has one: desktop LCD panels render dark tones darker than a phone's OLED.

private val DarkColors = darkColorScheme(
    primary = Color(Palette.DARK_PRIMARY),
    onPrimary = Color(Palette.DARK_ON_PRIMARY),
    primaryContainer = Color(Palette.DARK_PRIMARY_CONTAINER),
    onPrimaryContainer = Color(Palette.DARK_ON_PRIMARY_CONTAINER),
    secondary = Color(Palette.DARK_SECONDARY),
    onSecondary = Color(Palette.DARK_ON_SECONDARY),
    secondaryContainer = Color(Palette.DARK_SECONDARY_CONTAINER),
    onSecondaryContainer = Color(Palette.DARK_ON_SECONDARY_CONTAINER),
    tertiary = Color(Palette.DARK_TERTIARY),
    onTertiary = Color(Palette.DARK_ON_TERTIARY),
    tertiaryContainer = Color(Palette.DARK_TERTIARY_CONTAINER),
    onTertiaryContainer = Color(Palette.DARK_ON_TERTIARY_CONTAINER),
    error = Color(Palette.DARK_ERROR),
    onError = Color(Palette.DARK_ON_ERROR),
    errorContainer = Color(Palette.DARK_ERROR_CONTAINER),
    onErrorContainer = Color(Palette.DARK_ON_ERROR_CONTAINER),
    background = Color(Palette.DARK_BACKGROUND_LIFTED),
    onBackground = Color(Palette.DARK_ON_BACKGROUND),
    surface = Color(Palette.DARK_SURFACE_LIFTED),
    onSurface = Color(Palette.DARK_ON_SURFACE),
    surfaceVariant = Color(Palette.DARK_SURFACE_VARIANT_LIFTED),
    onSurfaceVariant = Color(Palette.DARK_ON_SURFACE_VARIANT),
    outline = Color(Palette.DARK_OUTLINE_LIFTED),
    outlineVariant = Color(Palette.DARK_OUTLINE_VARIANT),
    surfaceDim = Color(Palette.DARK_SURFACE_DIM_LIFTED),
    surfaceBright = Color(Palette.DARK_SURFACE_BRIGHT),
    inverseSurface = Color(Palette.DARK_INVERSE_SURFACE),
    inverseOnSurface = Color(Palette.DARK_INVERSE_ON_SURFACE),
    inversePrimary = Color(Palette.DARK_INVERSE_PRIMARY),
    surfaceContainerLowest = Color(Palette.DARK_SURFACE_CONTAINER_LOWEST_LIFTED),
    surfaceContainerLow = Color(Palette.DARK_SURFACE_CONTAINER_LOW_LIFTED),
    surfaceContainer = Color(Palette.DARK_SURFACE_CONTAINER_LIFTED),
    surfaceContainerHigh = Color(Palette.DARK_SURFACE_CONTAINER_HIGH_LIFTED),
    surfaceContainerHighest = Color(Palette.DARK_SURFACE_CONTAINER_HIGHEST_LIFTED),
)

private val LightColors = lightColorScheme(
    primary = Color(Palette.LIGHT_PRIMARY),
    onPrimary = Color(Palette.LIGHT_ON_PRIMARY),
    primaryContainer = Color(Palette.LIGHT_PRIMARY_CONTAINER),
    onPrimaryContainer = Color(Palette.LIGHT_ON_PRIMARY_CONTAINER),
    secondary = Color(Palette.LIGHT_SECONDARY),
    onSecondary = Color(Palette.LIGHT_ON_SECONDARY),
    secondaryContainer = Color(Palette.LIGHT_SECONDARY_CONTAINER),
    onSecondaryContainer = Color(Palette.LIGHT_ON_SECONDARY_CONTAINER),
    tertiary = Color(Palette.LIGHT_TERTIARY),
    onTertiary = Color(Palette.LIGHT_ON_TERTIARY),
    tertiaryContainer = Color(Palette.LIGHT_TERTIARY_CONTAINER),
    onTertiaryContainer = Color(Palette.LIGHT_ON_TERTIARY_CONTAINER),
    error = Color(Palette.LIGHT_ERROR),
    onError = Color(Palette.LIGHT_ON_ERROR),
    errorContainer = Color(Palette.LIGHT_ERROR_CONTAINER),
    onErrorContainer = Color(Palette.LIGHT_ON_ERROR_CONTAINER),
    background = Color(Palette.LIGHT_BACKGROUND_LIFTED),
    onBackground = Color(Palette.LIGHT_ON_BACKGROUND),
    surface = Color(Palette.LIGHT_SURFACE),
    onSurface = Color(Palette.LIGHT_ON_SURFACE),
    surfaceVariant = Color(Palette.LIGHT_SURFACE_VARIANT),
    onSurfaceVariant = Color(Palette.LIGHT_ON_SURFACE_VARIANT),
    outline = Color(Palette.LIGHT_OUTLINE),
    outlineVariant = Color(Palette.LIGHT_OUTLINE_VARIANT),
    surfaceDim = Color(Palette.LIGHT_SURFACE_DIM),
    surfaceBright = Color(Palette.LIGHT_SURFACE_BRIGHT_LIFTED),
    inverseSurface = Color(Palette.LIGHT_INVERSE_SURFACE),
    inverseOnSurface = Color(Palette.LIGHT_INVERSE_ON_SURFACE),
    inversePrimary = Color(Palette.LIGHT_INVERSE_PRIMARY),
    surfaceContainerLowest = Color(Palette.LIGHT_SURFACE_CONTAINER_LOWEST),
    surfaceContainerLow = Color(Palette.LIGHT_SURFACE_CONTAINER_LOW),
    surfaceContainer = Color(Palette.LIGHT_SURFACE_CONTAINER),
    surfaceContainerHigh = Color(Palette.LIGHT_SURFACE_CONTAINER_HIGH),
    surfaceContainerHighest = Color(Palette.LIGHT_SURFACE_CONTAINER_HIGHEST),
)

// `runCatching`: a jar repacked without its fonts should still open the vault, in the platform's own face.
private val InterFamily: FontFamily = runCatching {
    FontFamily(
        Font(resource = "fonts/${Bundled.REGULAR.desktop}", weight = FontWeight.Normal),
        Font(resource = "fonts/${Bundled.MEDIUM.desktop}", weight = FontWeight.Medium),
        Font(resource = "fonts/${Bundled.SEMI_BOLD.desktop}", weight = FontWeight.SemiBold),
        Font(resource = "fonts/${Bundled.BOLD.desktop}", weight = FontWeight.Bold),
    )
}.getOrDefault(FontFamily.Default)

private fun style(scale: TypeScale.Style) = TextStyle(
    fontFamily = InterFamily,
    fontWeight = FontWeight(scale.weight),
    fontSize = scale.sizeSp.sp,
    lineHeight = scale.lineHeightSp.sp,
    letterSpacing = (scale.letterSpacingCentiSp / 100f).sp,
)

private val AppTypography = Typography(
    displayLarge = style(TypeScale.displayLarge),
    displayMedium = style(TypeScale.displayMedium),
    displaySmall = style(TypeScale.displaySmall),
    headlineLarge = style(TypeScale.headlineLarge),
    headlineMedium = style(TypeScale.Desktop.headlineMedium),
    headlineSmall = style(TypeScale.Desktop.headlineSmall),
    titleLarge = style(TypeScale.Desktop.titleLarge),
    titleMedium = style(TypeScale.Desktop.titleMedium),
    titleSmall = style(TypeScale.Desktop.titleSmall),
    bodyLarge = style(TypeScale.Desktop.bodyLarge),
    bodyMedium = style(TypeScale.Desktop.bodyMedium),
    bodySmall = style(TypeScale.Desktop.bodySmall),
    labelLarge = style(TypeScale.Desktop.labelLarge),
    labelMedium = style(TypeScale.Desktop.labelMedium),
    labelSmall = style(TypeScale.Desktop.labelSmall),
)

/** For what is read character by character. Left to right whatever the system language is. */
val CodeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = TypeScale.Desktop.code.sizeSp.sp,
    lineHeight = TypeScale.Desktop.code.lineHeightSp.sp,
    letterSpacing = (TypeScale.Desktop.code.letterSpacingCentiSp / 100f).sp,
    textDirection = TextDirection.Ltr,
)

/** Drawn in a field for each character of a hidden secret. */
const val HiddenMark = '●'

/** Sized so that a [HiddenMark] is as large as a dot on an entry's page ([Metrics.Mask]). */
val HiddenStyle = CodeStyle.copy(
    fontFamily = InterFamily,
    fontSize = 10.7.sp,
    lineHeight = 16.sp,
    letterSpacing = 2.5.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** For a pairing code. */
val CodeLargeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = TypeScale.codeLarge.sizeSp.sp,
    lineHeight = TypeScale.codeLarge.lineHeightSp.sp,
    fontWeight = FontWeight(TypeScale.codeLarge.weight),
    letterSpacing = (TypeScale.codeLarge.letterSpacingCentiSp / 100f).sp,
    textDirection = TextDirection.Ltr,
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(Metrics.Radius.CHIP.dp),
    small = RoundedCornerShape(Metrics.Radius.FIELD.dp),
    medium = RoundedCornerShape(Metrics.Radius.TILE_HERO.dp),
    large = RoundedCornerShape(Metrics.Radius.CARD.dp),
    extraLarge = RoundedCornerShape(Metrics.Radius.SHEET.dp),
)

val CardShape = RoundedCornerShape(Metrics.Radius.CARD.dp)

val FieldShape = RoundedCornerShape(Metrics.Radius.FIELD.dp)

val PillShape = RoundedCornerShape(Metrics.Radius.PILL.dp)
val ButtonShape = RoundedCornerShape(Metrics.Radius.BUTTON.dp)

val ChipShape = RoundedCornerShape(Metrics.Radius.CHIP.dp)

/** No minimum control size: Material's 48dp is for fingers, and its invisible margin would widen every gap. */
@Composable
fun PassManagerDesktopTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
    ) {
        CompositionLocalProvider(
            LocalMinimumInteractiveComponentSize provides 0.dp,
            LocalContextMenuRepresentation provides TextMenu,
            content = content,
        )
    }
}
