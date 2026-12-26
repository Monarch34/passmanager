package com.passmanager.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error as errorText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics

/** [label] is for a screen reader. [padding] is inside the field, so that a tap in the margin writes too. */
@Composable
fun BareField(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    style: TextStyle,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minHeight: Dp = 0.dp,
    padding: PaddingValues = PaddingValues(),
    error: String? = null,
    focus: FocusRequester? = null,
) {
    val colours = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    // The text is the caller's; only the cursor is kept here.
    val used = LocalUse.current
    var typed by remember { mutableStateOf(TextFieldValue(value)) }
    val laidOut = remember { arrayOfNulls<TextLayoutResult>(1) }
    Column(modifier.fillMaxWidth().staysInSight(focused && singleLine)) {
        BasicTextField(
            value = typed.copy(text = value),
            onValueChange = {
                used()
                typed = it
                if (it.text != value) onValueChange(it.text)
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight)
                .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .semantics {
                    contentDescription = label
                    if (error != null) errorText(error)
                },
            singleLine = singleLine,
            textStyle = style.copy(color = colours.onSurface),
            cursorBrush = SolidColor(colours.primary),
            keyboardOptions = remember(singleLine) {
                keyboardFor(FieldInput.Prose, secret = false)
                    .copy(imeAction = if (singleLine) ImeAction.Next else ImeAction.Default)
            },
            onTextLayout = { laidOut[0] = it },
            decorationBox = { inner ->
                Box(
                    Modifier
                        .padding(padding)
                        .staysInSight(focused && !singleLine) { laidOut[0]?.lineAround(typed.selection.end) },
                ) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = style, color = colours.onSurfaceVariant)
                    }
                    inner()
                }
            },
        )
        if (error != null) {
            Text(
                error,
                Modifier.padding(
                    start = padding.calculateStartPadding(LocalLayoutDirection.current),
                    bottom = Metrics.Space.XS.dp,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colours.error,
            )
        }
    }
}
