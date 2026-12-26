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

/** [what] names the secret, for the tooltip and a screen reader. */
@Composable
fun RevealToggle(revealed: Boolean, what: String, onToggle: () -> Unit) {
    IconAction(
        if (revealed) Glyphs.HIDE else Glyphs.SHOW,
        if (revealed) "Hide the $what" else "Show the $what",
        onClick = onToggle,
    )
}

/** Four blocks, not a sliding bar, which would read as a share of the way to safe. */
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

private const val StrengthBar = 4

@Stable
class GeneratorState {
    var length by mutableFloatStateOf(PasswordRecipe.DefaultLength.toFloat())
    var uppercase by mutableStateOf(true)
    var digits by mutableStateOf(true)
    var symbols by mutableStateOf(true)
    var unambiguous by mutableStateOf(false)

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
        // Revealed because the sheet shows it before it is used; it lives as long as the sheet.
        PasswordGenerator.generate(recipe).reveal { it }
    }

    fun redraw() {
        nonce++
    }
}

/** Shows the password before it is used, because a site's own rules may not take it. */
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

        // Lower case has no switch, so a recipe always has at least one kind of character.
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
 * One inset on every side. The button is wider than its glyph, so its side is padded less; [PasswordLines] is padded so
 * that its first line is level with the glyph.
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

/** Broken by character count: the text layout would break after a "!" or a "-" and leave a line half empty. */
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

// No trimming: without the space above it, the first line would ride above the button.
private val DrawnStyle = CodeStyle.copy(
    fontSize = 18.sp,
    lineHeight = 26.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** A round handle on a thin rule, not Material's default. */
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
            // The rule starts half a handle in; drawn wider, it lines up with the text.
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

/** The whole row is the target. [inset] pads it for a card; in a sheet, only its highlight reaches into the margin. */
@Composable
fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    inset: Boolean = true,
    enabled: Boolean = true,
    /** [subtitle] lists characters, so it is drawn in the monospace, where I, l and 1 differ. */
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
