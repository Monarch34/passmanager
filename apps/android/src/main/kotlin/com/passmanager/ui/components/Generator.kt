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

/**
 * The generator's recipe and the password drawn from it, held apart from where they are shown.
 *
 * The generator is reached from two places — the editor, beside the field it fills, and the
 * drawer, on its own — and each puts its own answer somewhere different: "Use password" in a
 * sheet, "Copy" pinned under the screen. Both read [drawn] from here rather than having it
 * handed out of the middle of a composition.
 *
 * [longest] is where the length ends: a field may take no more. It is at least the recipe's own
 * [PasswordRecipe.MinLength].
 */
@Stable
class GeneratorState(val longest: Int = LongestPassword) {
    var length by mutableFloatStateOf(minOf(PasswordRecipe.DefaultLength, longest).toFloat())
    var uppercase by mutableStateOf(true)
    var digits by mutableStateOf(true)
    var symbols by mutableStateOf(true)
    var unambiguous by mutableStateOf(false)

    // Redrawn whenever the recipe changes, and on demand. The password itself is state, so that
    // opening the generator twice does not silently hand back the same one.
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

/**
 * The generator's own controls: a drawn password, the recipe behind it, and a way to draw
 * another.
 *
 * The password is shown rather than applied silently: one nobody has looked at is one nobody
 * noticed was rejected by the site's own rules, and the length and the alphabet are the two
 * things people actually want to change.
 */
@Composable
fun GeneratorControls(state: GeneratorState, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp)) {
        DrawnPassword(state)

        PanelCard {
            // No room of its own under the slider: its touch area already leaves as much there as
            // the label has above it.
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

            // Lower case is not offered as a switch, which is what keeps every reachable
            // combination legal: a recipe with no classes at all is refused outright, and this
            // way the user cannot ask for one.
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
 * The password itself, in a well of its own, with its strength under it. One ink for every
 * character: the monospace face already sets each one apart.
 *
 * The well keeps one inset on every side. The button's touch target is wider than its glyph,
 * so the padding on the button's side is the inset less that margin: glyph, password and meter
 * then stop at the same distance from the edge. The password is padded above and below by what
 * centres one of its lines on the button, so its first line sits level with the glyph and the
 * gap under its last line is the same however many lines it takes.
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

/**
 * The password in full lines.
 *
 * Monospace, like every other secret: it is about to be read character by character into
 * somebody else's form. It wraps rather than ellipsising — a password with its end cut off is
 * not a password — but not where the text layout would wrap it: that breaks where a word may
 * end, after a "!" or a "-", and can leave a first line half empty for no reason the reader can
 * see. Here every character is as wide as the next, so the cut is a count: each line holds as
 * many characters as fit, and the last whatever is left.
 */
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

// Every line keeps its full height, the spare split evenly above and below the glyphs. Left to
// the default, the space over the first line is trimmed away, the block comes out shorter than
// the line height says, and the first line rides above the button it is centred on.
//
// Without the code face's tracking, which made a password of the length the generator opens with
// a little wider than its sheet on a 360 dp phone: the last character stood alone on a second line
// (R-FLOW-35).
private val DrawnStyle = CodeStyle.copy(
    fontSize = 20.sp,
    lineHeight = 30.sp,
    letterSpacing = 0.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/**
 * The length, as a round handle on a thin rule: the filled part is the length chosen, the rest
 * is what the range still allows. Drawn here rather than left to Material's default, whose bar
 * is thick and whose handle is an upright line with a notch cut round it. The slots for the
 * handle and the rule are still marked experimental in Material 3; the opt-in stops here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LengthSlider(state: GeneratorState) {
    val filled = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.outlineVariant
    Slider(
        value = state.length,
        onValueChange = { state.length = it },
        valueRange = PasswordRecipe.MinLength.toFloat()..state.longest.toFloat(),
        // Its rule starts half a handle in, less its own round end; drawn that much wider, it lines
        // up with the words above.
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

/** The longest the generator offers to draw, for a field that sets no limit of its own. */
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
            // In the face the password itself is drawn in, where I, l and 1 do not look alike.
            Text(hint, style = CodeStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
