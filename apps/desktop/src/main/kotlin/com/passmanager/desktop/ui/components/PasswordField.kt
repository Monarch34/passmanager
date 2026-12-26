package com.passmanager.desktop.ui.components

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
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
import com.passmanager.desktop.ui.theme.CodeStyle
import com.passmanager.desktop.ui.theme.PillShape
import com.passmanager.domain.password.PasswordGenerator
import com.passmanager.domain.password.PasswordRecipe
import com.passmanager.domain.password.PasswordStrength
import kotlin.math.roundToInt

/**
 * A password field, with what it is worth written under it and a generator beside it.
 *
 * The meter is here rather than on a separate screen because the only moment the number can
 * change a decision is while the password is being typed or chosen. Shown afterwards it is
 * trivia.
 */
@Composable
fun PasswordField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var revealed by remember { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        PanelField(
            label,
            value,
            onValueChange,
            secret = true,
            revealed = revealed,
            trailing = {
                IconAction(
                    Glyphs.GENERATE,
                    "Generate a password",
                    onClick = { generating = true },
                    tint = MaterialTheme.colorScheme.primary,
                )
                RevealToggle(revealed, "password") { revealed = !revealed }
            },
        )
        if (value.isNotEmpty()) StrengthMeter(remember(value) { PasswordStrength.of(value) })
    }

    if (generating) {
        GeneratorSheet(
            onCancel = { generating = false },
            onUse = {
                onValueChange(it)
                generating = false
            },
        )
    }
}

/** The eye inside a secret field. [what] names the secret, so the control says which one it shows. */
@Composable
fun RevealToggle(revealed: Boolean, what: String, onToggle: () -> Unit) {
    IconAction(
        if (revealed) Glyphs.HIDE else Glyphs.SHOW,
        if (revealed) "Hide the $what" else "Show the $what",
        onClick = onToggle,
    )
}

/**
 * How strong a password is, as four blocks and a sentence.
 *
 * Four segments rather than one sliding bar, as on the phone: a continuous bar invites the
 * reading that a password at 70 % is 70 % of the way to safe, which is not what the number
 * means; four lit or unlit blocks say "this band, out of four" and nothing more.
 */
@Composable
fun StrengthMeter(strength: PasswordStrength, modifier: Modifier = Modifier, detail: String? = null) {
    val colour = when (strength.band) {
        PasswordStrength.Band.Trivial, PasswordStrength.Band.Weak -> MaterialTheme.colorScheme.error
        PasswordStrength.Band.Reasonable -> MaterialTheme.colorScheme.onSurfaceVariant
        PasswordStrength.Band.Strong -> MaterialTheme.colorScheme.primary
    }
    val lit = strength.band.ordinal + 1

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp)) {
            repeat(PasswordStrength.Band.entries.size) { segment ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(StrengthBar.dp)
                        .background(
                            if (segment < lit) colour else MaterialTheme.colorScheme.outlineVariant,
                            PillShape,
                        )
                )
            }
        }
        Row {
            Text(strength.summary, style = MaterialTheme.typography.bodySmall, color = colour)
            if (detail != null) {
                Text(
                    " · $detail",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Thinner than the phone's: read at a desk's distance, beside text a step smaller. */
private const val StrengthBar = 4

/**
 * The generator's recipe and the password drawn from it, held apart from where they are shown,
 * as on the phone.
 */
@Stable
class GeneratorState {
    var length by mutableFloatStateOf(PasswordRecipe.DefaultLength.toFloat())
    var uppercase by mutableStateOf(true)
    var digits by mutableStateOf(true)
    var symbols by mutableStateOf(true)
    var unambiguous by mutableStateOf(false)

    // Redrawn whenever the recipe changes, and on demand.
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
        // Shown to be read before it is used; it lives as long as the sheet does.
        PasswordGenerator.generate(recipe).reveal { it }
    }

    fun redraw() {
        nonce++
    }
}

/**
 * The generator, in a sheet inside the window. It shows the password it drew — so it is never a
 * dialog (R-WINDOW-01) — and it shows it rather than applying it silently, because a password
 * nobody has looked at is one nobody noticed was rejected by the site's own rules.
 */
@Composable
fun GeneratorSheet(onCancel: () -> Unit, onUse: (String) -> Unit) {
    val state = remember { GeneratorState() }
    Sheet(
        title = "Generate a password",
        onCancel = onCancel,
        content = { GeneratorControls(state) },
        actions = {
            SheetCancel(onCancel)
            SheetConfirm("Use password", { onUse(state.drawn) })
        },
    )
}

@Composable
fun GeneratorControls(state: GeneratorState, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp)) {
        DrawnPassword(state)

        Column {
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

        // Lower case is not offered as a switch, which is what keeps every reachable combination
        // legal: a recipe with no classes at all is refused outright.
        Column {
            SwitchRow("Capitals", "A–Z", state.uppercase, inset = false, characters = true) { state.uppercase = it }
            SwitchRow("Digits", "0–9", state.digits, inset = false, characters = true) { state.digits = it }
            SwitchRow("Symbols", "!@#$%", state.symbols, inset = false, characters = true) { state.symbols = it }
            SwitchRow(
                "Avoid lookalike characters",
                "Il1 O0 []{}",
                state.unambiguous,
                inset = false,
                characters = true,
            ) { state.unambiguous = it }
        }
    }
}

private const val MaxLength = 64f

@Composable
private fun DrawnPassword(state: GeneratorState) {
    DrawnPasswordWell(
        state.drawn,
        bits = PasswordGenerator.bits(state.recipe).roundToInt(),
        onRedraw = state::redraw,
    )
}

/**
 * The drawn password in a well of its own, with its strength under it. One ink for every
 * character: the monospace face already sets each one apart.
 *
 * The well keeps one inset on every side. The button is wider than its glyph, so the padding on
 * the button's side is the inset less that margin: glyph, password and meter then stop at the
 * same distance from the edge. The password is padded above and below by what centres one of
 * its lines on the button, so its first line sits level with the glyph and the gap under its
 * last line is the same however many lines it takes.
 */
@Composable
internal fun DrawnPasswordWell(drawn: String, bits: Int, onRedraw: () -> Unit) {
    val strength = remember(drawn) { PasswordStrength.of(drawn) }
    val inset = Metrics.Space.M.dp
    val margin = ((IconActionSize - Metrics.Size.GLYPH_INLINE) / 2).dp
    val line = with(LocalDensity.current) { DrawnStyle.lineHeight.toDp() }
    val leading = ((IconActionSize.dp - line) / 2).coerceAtLeast(0.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(Metrics.Radius.TILE_HERO.dp))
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
 * The password in full lines. Left to the text layout it breaks where a word may end, after a
 * "!" or a "-", and can leave a first line half empty; here every character is as wide as the
 * next, so the cut is a count: each line holds as many characters as fit, the last whatever is
 * left.
 */
@Composable
private fun PasswordLines(drawn: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val advance = remember(measurer) {
        measurer.measure(Sample, DrawnStyle).size.width.toFloat() / Sample.length
    }
    BoxWithConstraints(modifier) {
        val fits = (constraints.maxWidth / advance).toInt().coerceAtLeast(1)
        Text(drawn.chunked(fits).joinToString("\n"), style = DrawnStyle, color = MaterialTheme.colorScheme.onSurface)
    }
}

private const val Sample = "MMMMMMMMMMMMMMMM"

// Every line keeps its full height, the spare split evenly above and below the glyphs; left to
// the default, the space over the first line is trimmed and it rides above the button.
private val DrawnStyle = CodeStyle.copy(
    fontSize = 18.sp,
    lineHeight = 26.sp,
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
        valueRange = PasswordRecipe.MinLength.toFloat()..MaxLength,
        modifier = Modifier
            // Its rule starts half a handle in; drawn that much wider, it lines up with the words.
            .bleed(((Metrics.Size.SLIDER_THUMB - Metrics.Size.SLIDER_TRACK) / 2).dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .semantics { contentDescription = "Length, ${state.length.roundToInt()} characters" },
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

/**
 * A setting that is on or off, the whole row its target. [inset] pads it for a card; in a sheet its
 * words sit on the sheet's own margin, and what marks it under the pointer reaches into that margin.
 */
@Composable
fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    inset: Boolean = true,
    enabled: Boolean = true,
    /** [subtitle] lists characters: drawn as a password is, so that I, l and 1 can be told apart. */
    characters: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    val small = MaterialTheme.typography.bodySmall
    Row(
        (if (inset) Modifier else Modifier.bleed(Metrics.Space.S.dp).clip(ListRowShape))
            .fillMaxWidth()
            .heightIn(min = SwitchRowHeight.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(
                horizontal = if (inset) Metrics.Space.M.dp else Metrics.Space.S.dp,
                vertical = if (inset) Metrics.Space.S.dp else Metrics.Space.XS.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingText(
            title,
            subtitle,
            Modifier.weight(1f),
            if (characters) CodeStyle.copy(fontSize = small.fontSize, lineHeight = small.lineHeight) else small,
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

private const val SwitchRowHeight = 52
