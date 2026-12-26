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

/**
 * A field to type into, named above itself.
 *
 * The phone puts the name inside the field, where it doubles as the placeholder, because a phone
 * has no width to spare. A desk has the width and a pointer: a name above a form's fields lines
 * every one of them up in a column the eye can run down, and it does not move when typing starts.
 *
 * The box is filled rather than outlined, as on the phone. Its edge is a hairline at rest, the
 * outline colour under the pointer, and a two-point ring in the accent while it has the keyboard
 * — or in red while what it holds is wrong, which it keeps while being fixed.
 *
 * [onSubmit] answers the Enter key, which on a keyboard is how a passphrase or a search is
 * finished; a desktop form whose Enter key does nothing feels broken. [trailing] sits inside the
 * box at its end: the eye, the generator, nothing that is not about this field.
 */
@Composable
fun PanelField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    revealed: Boolean = false,
    singleLine: Boolean = true,
    supporting: String? = null,
    error: Boolean = false,
    onSubmit: (() -> Unit)? = null,
    /** What a value looks like, in faint ink until there is one. */
    placeholder: String? = null,
    /** Lets a screen that asks for one thing put the caret in it. */
    focusRequester: FocusRequester? = null,
    /** What is drawn between a value's digits without being part of it; a mask goes before it. */
    drawnAs: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val colours = MaterialTheme.colorScheme
    var typed by remember { mutableStateOf(value.endedByCaret()) }
    // A field may hold something other than what was typed, 05 for a 5. The caret then goes to the
    // end of it, where typing carries on.
    val kept = if (typed.text == value) typed else value.endedByCaret()
    // What was typed goes with it: a passphrase emptied on submit is not to stay here.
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
        FieldBox(interaction, error, singleLine, hasTrailing = trailing != null) {
            BasicTextField(
                // Left, a line longer than the field goes back to its start.
                value = if (focused) kept else TextFieldValue(value),
                onValueChange = {
                    // Losing the keyboard reports the same text again.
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
                // A secret is shown in letters that tell I from l.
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
                // About the field, so in the field's quiet ink; an action of its own passes its
                // own colour.
                CompositionLocalProvider(LocalContentColor provides colours.onSurfaceVariant) { trailing() }
            }
        }
        if (supporting != null) {
            Text(
                supporting,
                // What is wrong is said after a button was pressed, away from where it is written.
                if (error) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                style = MaterialTheme.typography.bodySmall,
                color = if (error) colours.error else colours.onSurfaceVariant,
            )
        }
    }
}

/** What a field is called, over it; also what is chosen in a form instead of typed. */
@Composable
internal fun FieldLabel(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color)
}

/**
 * The room round what is typed. It is the field's own and not the box's: a click on it puts the
 * caret in the field, where one on the box did nothing.
 */
private fun Modifier.fieldInset(hasTrailing: Boolean): Modifier = padding(
    start = Metrics.Space.S.dp,
    top = FieldTextInset.dp,
    end = if (hasTrailing) 0.dp else Metrics.Space.S.dp,
    bottom = FieldTextInset.dp,
)

/**
 * The box every typed value sits in: the fill, the edge and the ring, and nothing about what is
 * typed. Shared by the form field and the search field so the two cannot drift apart.
 */
@Composable
internal fun FieldBox(
    interaction: MutableInteractionSource,
    error: Boolean,
    singleLine: Boolean,
    hasTrailing: Boolean,
    modifier: Modifier = Modifier,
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
        content = content,
    )
}

/**
 * The search field at the top of a list. The glyph says what it is, so it carries no name above
 * it; Escape empties it, the way every search box on a desk does.
 */
@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    /** Lets the screen put the caret here, as a list that is mostly searched does on open. */
    focusRequester: FocusRequester? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    // The text is the caller's; what is kept here is where the caret is in it.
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

/** This text with the caret after it, where typing goes on. */
private fun String.endedByCaret() = TextFieldValue(this, TextRange(length))

/** The [field] a page opens with: the caret is put in it, so that typing goes somewhere at once. */
@Composable
fun rememberFirstField(field: FocusRequester = remember { FocusRequester() }): FocusRequester {
    LaunchedEffect(Unit) { field.requestFocus() }
    return field
}

/** Enter finishes the field, for a field that has something to finish. */
internal fun Modifier.submitOnEnter(onSubmit: (() -> Unit)?): Modifier =
    if (onSubmit == null) this else onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && (event.key == Key.Enter || event.key == Key.NumPadEnter)) {
            onSubmit()
            true
        } else {
            false
        }
    }

/** Takes no key and no click while [busy], and looks no different: a save is over before it would be seen. */
internal fun Modifier.stillWhile(busy: Boolean): Modifier = if (!busy) this else this
    .onPreviewKeyEvent { true }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

/** The space between a field's name and its box, and between the box and its hint. */
private const val FieldGap = 6

/** Above and below the typed line, which is what makes the box [Metrics.Size.FIELD_DESKTOP] tall. */
private const val FieldTextInset = 10

/** How tall a field for prose is before anything is typed into it. */
private const val MultilineRows = 4
