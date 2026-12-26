package com.passmanager.desktop.link.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.components.submitOnEnter
import com.passmanager.desktop.ui.theme.CodeStyle
import com.passmanager.desktop.ui.theme.FieldShape

internal const val CodeLength = 6

/**
 * The pairing code, a box to a digit and grouped as the phone groups it: 482 913.
 *
 * It is one field, not six, so a paste, Backspace and a screen reader find one code. Its caret
 * stays behind the last digit, and the box the next digit goes to is the one with the ring. Only
 * the whole code can be selected, to be typed over, and then every box in use has it.
 */
@Composable
internal fun CodeField(
    code: String,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester,
    /** What was wrong with the last code; said in red until a new one is begun. */
    status: String?,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colours = MaterialTheme.colorScheme
    var selected by remember { mutableStateOf(false) }
    val wrong = status != null && code.isEmpty()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        BasicTextField(
            value = TextFieldValue(code, TextRange(if (selected) 0 else code.length, code.length)),
            onValueChange = {
                selected = it.text == code && it.selection.length == code.length
                onCodeChange(codeAfter(code, it.text))
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .submitOnEnter(onSubmit)
                .semantics {
                    contentDescription = "Code"
                    if (wrong) error(status)
                },
            singleLine = true,
            interactionSource = interaction,
            decorationBox = { text ->
                Box {
                    // A number runs left to right in every language.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
                            val next = code.length.coerceAtMost(CodeLength - 1)
                            repeat(CodeLength) { at ->
                                if (at == CodeLength / 2) Spacer(Modifier.width(Metrics.Space.XS.dp))
                                val ringed = if (selected && code.isNotEmpty()) at < code.length else at == next
                                Digit(code.getOrNull(at), ringed = focused && ringed, wrong)
                            }
                        }
                    }
                    // What is typed is drawn in the boxes; the field itself has to be somewhere.
                    Box(Modifier.alpha(0f)) { text() }
                }
            },
        )
        if (status != null) {
            Text(
                status,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = if (wrong) colours.error else colours.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RowScope.Digit(digit: Char?, ringed: Boolean, wrong: Boolean) {
    val colours = MaterialTheme.colorScheme
    val width = if (ringed) Metrics.Stroke.FOCUS else Metrics.Stroke.FIELD
    val edge = when {
        wrong -> colours.error
        ringed -> colours.primary
        digit != null -> colours.outline
        else -> colours.outlineVariant
    }
    Box(
        Modifier
            .weight(1f)
            .height(DigitHeight.dp)
            .background(colours.surfaceContainerHigh, FieldShape)
            .border(width.dp, edge, FieldShape),
        contentAlignment = Alignment.Center,
    ) {
        if (digit != null) Text(digit.toString(), style = DigitStyle, color = colours.onSurface)
    }
}

/** The digits of [typed]; a whole code pasted behind [code] is a second try and takes its place. */
private fun codeAfter(code: String, typed: String): String {
    val digits = typed.filter { it in '0'..'9' }
    val added = digits.removePrefix(code)
    return (if (added.length >= CodeLength) added else digits).take(CodeLength)
}

/** A little taller than wide, as a box for one character is. */
private const val DigitHeight = 56
private val DigitStyle = CodeStyle.copy(fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = 0.sp)
