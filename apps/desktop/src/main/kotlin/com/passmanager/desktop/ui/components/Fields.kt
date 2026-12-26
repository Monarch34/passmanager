package com.passmanager.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error as errorText
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.theme.CodeStyle
import com.passmanager.desktop.ui.theme.FieldShape
import com.passmanager.desktop.ui.theme.HiddenMark
import com.passmanager.desktop.ui.theme.HiddenStyle

/** [onSubmit] answers Enter. [trailing] sits inside the box, at its end. */
@Composable
fun PanelField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    revealed: Boolean = false,
    /** For a secret that is in plain sight while it is typed. */
    copiedAsSecret: Boolean = secret,
    singleLine: Boolean = true,
    supporting: String? = null,
    error: Boolean = false,
    onSubmit: (() -> Unit)? = null,
    /** Shown in faint ink while the field is empty. */
    placeholder: String? = null,
    focusRequester: FocusRequester? = null,
    /** Draws separators that are not part of the value; not used while a secret is masked. */
    drawnAs: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val colours = MaterialTheme.colorScheme
    var typed by remember { mutableStateOf(value.endedByCaret()) }
    // The caller may change what was typed, 5 to 05; the caret then goes to the end.
    val kept = if (typed.text == value) typed else value.endedByCaret()
    // Forget the old text at once: a passphrase cleared on submit must not stay here.
    SideEffect { typed = kept }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FieldGap.dp)) {
        FieldLabel(
            label,
            when {
                error -> colours.error
                focused -> colours.primary
                else -> colours.onSurfaceVariant
            },
        )
        val clipboard = if (copiedAsSecret) clipboardThrough(LocalSecretCopy.current) else LocalClipboard.current
        FieldBox(interaction, error, singleLine, hasTrailing = trailing != null, clipboard = clipboard) {
            BasicTextField(
                // Without focus, a line longer than the field shows its start.
                value = if (focused) kept else TextFieldValue(value),
                onValueChange = {
                    // Losing focus reports the same text again.
                    val changed = it.text != typed.text
                    typed = it
                    if (changed) onValueChange(it.text)
                },
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused }
                    .typingReturns()
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .submitOnEnter(if (singleLine) onSubmit else null)
                    .semantics {
                        contentDescription = label
                        if (error && supporting != null) errorText(supporting)
                    },
                singleLine = singleLine,
                minLines = if (singleLine) 1 else MultilineRows,
                interactionSource = interaction,
                // A shown secret uses letters that tell I from l.
                textStyle = when {
                    !secret -> MaterialTheme.typography.bodyLarge
                    revealed -> CodeStyle
                    else -> HiddenStyle
                }.copy(color = colours.onSurface),
                cursorBrush = SolidColor(colours.primary),
                visualTransformation = if (secret && !revealed) PasswordVisualTransformation(HiddenMark) else drawnAs,
                decorationBox = { text ->
                    Box(Modifier.fieldInset(hasTrailing = trailing != null), propagateMinConstraints = true) {
                        if (placeholder != null && value.isEmpty()) {
                            Text(
                                placeholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colours.onSurfaceVariant.copy(alpha = Metrics.Alpha.DISABLED / 100f),
                                maxLines = 1,
                            )
                        }
                        text()
                    }
                },
            )
            if (trailing != null) {
                CompositionLocalProvider(LocalContentColor provides colours.onSurfaceVariant) { trailing() }
            }
        }
        if (supporting != null) {
            Text(
                supporting,
                // Announced, because the button that was pressed is elsewhere.
                if (error) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                style = MaterialTheme.typography.bodySmall,
                color = if (error) colours.error else colours.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun FieldLabel(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color)
}

/** Part of the field, not of the box, so that a click on it places the caret. */
private fun Modifier.fieldInset(hasTrailing: Boolean): Modifier = padding(
    start = Metrics.Space.S.dp,
    top = FieldTextInset.dp,
    end = if (hasTrailing) 0.dp else Metrics.Space.S.dp,
    bottom = FieldTextInset.dp,
)

/** The fill and edge shared by the form field and the search field. */
@Composable
internal fun FieldBox(
    interaction: MutableInteractionSource,
    error: Boolean,
    singleLine: Boolean,
    hasTrailing: Boolean,
    modifier: Modifier = Modifier,
    clipboard: Clipboard = LocalClipboard.current,
    content: @Composable RowScope.() -> Unit,
) {
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val colours = MaterialTheme.colorScheme
    val (width, edge) = when {
        error -> (if (focused) Metrics.Stroke.FOCUS else Metrics.Stroke.FIELD) to colours.error
        focused -> Metrics.Stroke.FOCUS to colours.primary
        hovered -> Metrics.Stroke.FIELD to colours.outline
        else -> Metrics.Stroke.FIELD to colours.outlineVariant
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Metrics.Size.FIELD_DESKTOP.dp)
            .background(colours.surfaceContainerHigh, FieldShape)
            .border(width.dp, edge, FieldShape)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Text)
            .padding(end = if (hasTrailing) Metrics.Space.XXS.dp else 0.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
    ) {
        CompositionLocalProvider(LocalClipboard provides clipboard) { content() }
    }
}

/** Escape empties it. */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    focusRequester: FocusRequester? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    // The text is the caller's; only the caret is kept here.
    var typed by remember { mutableStateOf(query.endedByCaret()) }
    FieldBox(interaction, error = false, singleLine = true, hasTrailing = query.isNotEmpty(), modifier = modifier) {
        BasicTextField(
            value = typed.copy(text = query),
            onValueChange = {
                typed = it
                if (it.text != query) onQueryChange(it.text)
            },
            modifier = Modifier
                .weight(1f)
                .typingReturns()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && query.isNotEmpty()) {
                        onQueryChange("")
                        true
                    } else {
                        false
                    }
                }
                .semantics { contentDescription = placeholder },
            singleLine = true,
            interactionSource = interaction,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { text ->
                Row(
                    Modifier.fieldInset(hasTrailing = query.isNotEmpty()),
                    horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(
                        Glyphs.SEARCH,
                        label = null,
                        size = Metrics.Size.GLYPH_INLINE,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(Modifier.weight(1f), propagateMinConstraints = true) {
                        if (query.isEmpty()) {
                            Text(
                                placeholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        text()
                    }
                }
            },
        )
        if (query.isNotEmpty()) {
            IconAction(Glyphs.CLOSE, "Clear the search", onClick = { onQueryChange("") })
        }
    }
}

private fun String.endedByCaret() = TextFieldValue(this, TextRange(length))

@Composable
fun rememberFirstField(field: FocusRequester = remember { FocusRequester() }): FocusRequester {
    LaunchedEffect(Unit) { field.requestFocus() }
    return field
}

internal fun Modifier.submitOnEnter(onSubmit: (() -> Unit)?): Modifier =
    if (onSubmit == null) this else onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && (event.key == Key.Enter || event.key == Key.NumPadEnter)) {
            onSubmit()
            true
        } else {
            false
        }
    }

/** Takes no key and no click while [busy], and looks no different: a save is over before a change would be seen. */
internal fun Modifier.stillWhile(busy: Boolean): Modifier = if (!busy) this else this
    .onPreviewKeyEvent { true }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

private const val FieldGap = 6

/** With the text's line, this makes the box [Metrics.Size.FIELD_DESKTOP] tall. */
private const val FieldTextInset = 10

private const val MultilineRows = 4
