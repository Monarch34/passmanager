package com.passmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.width
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.ui.theme.PillShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.passmanager.domain.password.PasswordStrength

/** [shown] is for a password the owner did not type, which can be read from the start (R-FLOW-23). */
@Composable
fun PasswordField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    focus: FocusRequester? = null,
    shown: Boolean = false,
    onSuggest: (() -> Unit)? = null,
    onGenerate: (() -> Unit)?,
) {
    var revealed by remember { mutableStateOf(shown) }

    CardField(
        Glyphs.KEY, label, value, onValueChange, modifier,
        secret = true,
        revealed = revealed,
        error = error,
        focus = focus,
        trailing = {
            if (onGenerate != null) {
                IconAction(
                    Glyphs.GENERATE,
                    "Generate a password",
                    onClick = onGenerate,
                    size = Metrics.Size.GLYPH_INLINE,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            RevealAction(revealed, "password") { revealed = !revealed }
        },
    ) {
        if (value.isNotEmpty()) {
            StrengthMeter(
                remember(value) { PasswordStrength.of(value) },
                Modifier.padding(start = CardFieldInset, end = Metrics.Space.M.dp, bottom = Metrics.Space.S.dp),
            )
        } else if (onSuggest != null) {
            FieldOffers {
                Offer("Use a strong password") {
                    onSuggest()
                    revealed = true
                }
            }
        }
    }
}

/** A secret that is typed off paper. [called] is its name in the eye's label. */
@Composable
fun HiddenField(
    glyph: String,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    called: String,
    modifier: Modifier = Modifier,
    input: FieldInput = FieldInput.Prose,
    transform: VisualTransformation? = null,
    supporting: String? = null,
    error: String? = null,
    focus: FocusRequester? = null,
) {
    var revealed by remember { mutableStateOf(false) }
    CardField(
        glyph, label, value, onValueChange, modifier,
        secret = true,
        revealed = revealed,
        input = input,
        transform = transform,
        supporting = supporting,
        error = error,
        focus = focus,
        trailing = { RevealAction(revealed, called) { revealed = !revealed } },
    )
}

@Composable
fun FieldOffers(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        Modifier.padding(start = CardFieldInset, end = Metrics.Space.M.dp, bottom = Metrics.Space.XS.dp),
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
        content = content,
    )
}

@Composable
fun Offer(text: String, onClick: () -> Unit) = CategoryChip(text, selected = null, onClick)

@Composable
fun RevealAction(revealed: Boolean, called: String, onToggle: () -> Unit) {
    IconAction(
        if (revealed) Glyphs.HIDE else Glyphs.SHOW,
        if (revealed) "Hide the $called" else "Show the $called",
        onClick = onToggle,
        size = Metrics.Size.GLYPH_INLINE,
    )
}

@Composable
internal fun StrengthMeter(strength: PasswordStrength, modifier: Modifier = Modifier, detail: String? = null) {
    val colour = when (strength.band) {
        PasswordStrength.Band.Trivial, PasswordStrength.Band.Weak -> MaterialTheme.colorScheme.error
        PasswordStrength.Band.Reasonable -> MaterialTheme.colorScheme.onSurfaceVariant
        PasswordStrength.Band.Strong -> MaterialTheme.colorScheme.primary
    }
    val lit = strength.band.ordinal + 1

    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp),
        ) {
            repeat(PasswordStrength.Band.entries.size) { segment ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(Metrics.Size.STRENGTH_BAR.dp)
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


