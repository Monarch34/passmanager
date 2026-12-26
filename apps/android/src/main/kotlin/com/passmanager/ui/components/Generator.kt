package com.passmanager.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.password.PasswordGenerator
import com.passmanager.domain.password.PasswordRecipe
import com.passmanager.domain.password.PasswordStrength
import com.passmanager.ui.theme.CodeStyle
import kotlin.math.roundToInt

/** [longest] is the most characters the field takes, and at least [PasswordRecipe.MinLength]. */
@Stable
class GeneratorState(val longest: Int = LongestPassword) {
    var length by mutableFloatStateOf(minOf(PasswordRecipe.DefaultLength, longest).toFloat())
    var uppercase by mutableStateOf(true)
    var digits by mutableStateOf(true)
    var symbols by mutableStateOf(true)
    var unambiguous by mutableStateOf(false)

    // Read by [drawn], so that raising it draws another password.
    private var nonce by mutableIntStateOf(0)

    val recipe: PasswordRecipe by derivedStateOf {
        PasswordRecipe(
            length = length.roundToInt(),
            uppercase = uppercase,
            digits = digits,
            symbols = symbols,
            avoidAmbiguous = unambiguous,
        )
    }

    val drawn: String by derivedStateOf {
        nonce
        PasswordGenerator.generate(recipe).reveal { it }
    }

    fun redraw() {
        nonce++
    }
}

@Composable
fun rememberGeneratorState(longest: Int = LongestPassword): GeneratorState =
    remember(longest) { GeneratorState(longest) }

@Composable
fun GeneratorControls(state: GeneratorState, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp)) {
        DrawnPassword(state)

        PanelCard {
            Column(Modifier.padding(horizontal = Metrics.Space.M.dp).padding(top = Metrics.Space.S.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Length", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${state.length.roundToInt()}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                LengthSlider(state)
            }
            PanelRowDivider()

            // Lower case is no switch: a recipe without any class is refused.
            Toggle("Capitals", "A–Z", state.uppercase) { state.uppercase = it }
            PanelRowDivider()
            Toggle("Digits", "0–9", state.digits) { state.digits = it }
            PanelRowDivider()
            Toggle("Symbols", "!@#$%", state.symbols) { state.symbols = it }
            PanelRowDivider()
            Toggle("Avoid lookalike characters", "Il1 O0 []{}", state.unambiguous) { state.unambiguous = it }
        }
    }
}

@Composable
private fun DrawnPassword(state: GeneratorState) {
    DrawnPasswordWell(
        state.drawn,
        bits = PasswordGenerator.bits(state.recipe).roundToInt(),
        onRedraw = state::redraw,
    )
}

/**
 * The button's touch target is wider than its glyph. The paddings take that margin off, so that glyph,
 * password and meter stop at the same distance from the edge.
 */
@Composable
internal fun DrawnPasswordWell(drawn: String, bits: Int, onRedraw: () -> Unit) {
    val strength = remember(drawn) { PasswordStrength.of(drawn) }
    val inset = Metrics.Space.M.dp
    val margin = ((Metrics.Size.TOUCH_TARGET - Metrics.Size.GLYPH) / 2).dp
    val line = with(LocalDensity.current) { DrawnStyle.lineHeight.toDp() }
    val leading = ((Metrics.Size.TOUCH_TARGET.dp - line) / 2).coerceAtLeast(0.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(Metrics.Radius.TILE_HERO.dp),
            )
            .padding(start = inset, top = inset - margin, end = inset - margin, bottom = inset),
        verticalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            PasswordLines(drawn, Modifier.weight(1f).padding(vertical = leading))
            IconAction(Glyphs.REFRESH, "Generate another password", onClick = onRedraw)
        }
        StrengthMeter(strength, Modifier.padding(end = margin), detail = "$bits bits")
    }
}

/** Cut by count: the text layout would break after a "!" or a "-" and leave a line half empty. */
@Composable
private fun PasswordLines(drawn: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val advance = remember(measurer) {
        measurer.measure(Sample, DrawnStyle).size.width.toFloat() / Sample.length
    }
    BoxWithConstraints(modifier) {
        val fits = (constraints.maxWidth / advance).toInt().coerceAtLeast(1)
        Text(
            drawn.chunked(fits).joinToString("\n"),
            style = DrawnStyle,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private const val Sample = "MMMMMMMMMMMMMMMM"

// Trim.None keeps the first line level with the button. No tracking: with it a password of the default
// length is wider than the sheet on a 360 dp phone (R-FLOW-35).
private val DrawnStyle = CodeStyle.copy(
    fontSize = 20.sp,
    lineHeight = 30.sp,
    letterSpacing = 0.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LengthSlider(state: GeneratorState) {
    val filled = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.outlineVariant
    Slider(
        value = state.length,
        onValueChange = { state.length = it },
        valueRange = PasswordRecipe.MinLength.toFloat()..state.longest.toFloat(),
        // The track starts half a thumb in, less its round end; drawn that much wider, it lines up with the words above.
        modifier = Modifier.bleed(((Metrics.Size.SLIDER_THUMB - Metrics.Size.SLIDER_TRACK) / 2).dp).semantics {
            contentDescription = "Length, ${state.length.roundToInt()} characters"
        },
        thumb = { Box(Modifier.size(Metrics.Size.SLIDER_THUMB.dp).background(filled, CircleShape)) },
        track = { slider ->
            Canvas(Modifier.fillMaxWidth().height(Metrics.Size.SLIDER_TRACK.dp)) {
                val y = size.height / 2
                val reach = size.width * slider.coercedValueAsFraction
                val (from, to) = when (layoutDirection) {
                    LayoutDirection.Ltr -> 0f to reach
                    LayoutDirection.Rtl -> size.width to size.width - reach
                }
                drawLine(rest, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
                drawLine(filled, Offset(from, y), Offset(to, y), size.height, StrokeCap.Round)
            }
        },
    )
}

/** For a field that sets no limit of its own. */
internal const val LongestPassword = 64

@Composable
private fun Toggle(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Metrics.Size.FIELD.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = Metrics.Space.M.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            // In the password's own face, where I, l and 1 do not look alike.
            Text(hint, style = CodeStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
