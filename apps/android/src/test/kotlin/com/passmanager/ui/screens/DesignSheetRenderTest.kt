package com.passmanager.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.passmanager.design.CategoryStyle
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.theme.CodeStyle
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.Test

/**
 * The palette and the type scale drawn as themselves, in both themes.
 *
 * Every other picture shows colours doing a job, where a wrong one is easy to miss and hard to
 * name. These two show each role beside its own name and, for the pairs that carry text, the
 * contrast ratio measured from the values actually in the theme — so a judgement about a colour
 * can be made about that colour rather than about a screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class DesignSheetRenderTest {

    private fun luminance(c: Color): Double {
        fun channel(v: Float): Double {
            val s = v.toDouble()
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }

    private fun ratio(a: Color, b: Color): Double {
        val x = luminance(a) + 0.05
        val y = luminance(b) + 0.05
        return max(x, y) / min(x, y)
    }

    private fun String.ratioText(on: Color, ink: Color) = "%s  %.1f:1".format(this, ratio(on, ink))

    @Composable
    private fun Swatch(name: String, fill: Color, ink: Color?, note: String = "") {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(44.dp).background(fill, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (ink != null) Text("Aa", style = MaterialTheme.typography.labelLarge, color = ink)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (ink != null) name.ratioText(fill, ink) else name,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    @Test
    fun `every colour role, with the contrast it gives`() {
        ScreenRenderer.drawEverywhere("sheet-colours") {
            val s = MaterialTheme.colorScheme
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            ) {
                Text("Colour roles", style = MaterialTheme.typography.titleLarge)
                Swatch("primary", s.primary, s.onPrimary)
                Swatch("primaryContainer", s.primaryContainer, s.onPrimaryContainer)
                Swatch("secondary", s.secondary, s.onSecondary)
                Swatch("secondaryContainer", s.secondaryContainer, s.onSecondaryContainer)
                Swatch("tertiary", s.tertiary, s.onTertiary)
                Swatch("tertiaryContainer", s.tertiaryContainer, s.onTertiaryContainer)
                Swatch("error", s.error, s.onError)
                Swatch("errorContainer", s.errorContainer, s.onErrorContainer)
                Swatch("background", s.background, s.onBackground)
                Swatch("surface", s.surface, s.onSurface)
                Swatch("surfaceVariant", s.surfaceVariant, s.onSurfaceVariant)
                Swatch("surfaceContainer", s.surfaceContainer, s.onSurface)
                Swatch("surfaceContainerHigh", s.surfaceContainerHigh, s.onSurface)
                Swatch("outline on surface", s.surface, s.outline, "borders need 3:1")
                Swatch("outlineVariant on surface", s.surface, s.outlineVariant, "hairlines")

                Text(
                    "Category tints",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 14.dp),
                )
                for (category in CategoryStyle.all) {
                    val tint = Color(category.tint(dark = luminance(s.background) < 0.2))
                    Swatch(category.key, s.surface, tint, "glyph on its tile")
                }
            }
        }
    }

    @Test
    fun `every type role at its real size`() {
        ScreenRenderer.drawEverywhere("sheet-type") {
            val t = MaterialTheme.typography
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                @Composable
                fun Line(name: String, style: TextStyle) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(104.dp),
                        )
                        Text("Şifreler 0123 Iİıl", style = style, maxLines = 1)
                    }
                }
                Line("headlineLarge", t.headlineLarge)
                Line("headlineSmall", t.headlineSmall)
                Line("titleLarge", t.titleLarge)
                Line("titleMedium", t.titleMedium)
                Line("titleSmall", t.titleSmall)
                Line("bodyLarge", t.bodyLarge)
                Line("bodyMedium", t.bodyMedium)
                Line("bodySmall", t.bodySmall)
                Line("labelLarge", t.labelLarge)
                Line("labelMedium", t.labelMedium)
                Line("labelSmall", t.labelSmall)
                Line("code", CodeStyle)
            }
        }
    }
}
