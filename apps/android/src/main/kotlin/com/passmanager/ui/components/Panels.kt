package com.passmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.error as errorText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.ui.theme.ButtonShape
import com.passmanager.ui.theme.CardShape
import com.passmanager.ui.theme.ChipShape
import com.passmanager.ui.theme.CodeStyle
import com.passmanager.ui.theme.FieldShape
import com.passmanager.ui.theme.HiddenMark
import com.passmanager.ui.theme.HiddenStyle

@Composable
fun PanelCard(modifier: Modifier = Modifier, shape: Shape = CardShape, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(Metrics.Stroke.HAIRLINE.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    ) { content() }
}

@Composable
fun PanelRowDivider(inset: Dp = Metrics.Space.M.dp) {
    HorizontalDivider(
        Modifier.padding(start = inset),
        thickness = Metrics.Stroke.HAIRLINE.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/** Where a row's text starts after a [CategoryTile]. */
val TileRowInset: Dp = (Metrics.Space.M + Metrics.Size.TILE + Metrics.Space.S).dp

/**
 * What a field holds, which decides its keyboard. Not `KeyboardOptions`: a caller could then give a secret
 * field an ordinary keyboard, which learns what is typed on it.
 */
enum class FieldInput {
    /** Ordinary writing, notes included: the keyboard corrects it, and may learn from it. */
    Prose,

    Name,

    Search,

    /** Usernames too: it keeps the keyboard from learning them. */
    Email,

    WebAddress,

    Phone,

    Date,

    Digits,
}

/**
 * Compose cannot say "do not suggest" or "do not learn", so the keyboard's type is the only lever. The
 * reference keyboard learns nothing in a password, e-mail, web address or filter field, nor on a keypad.
 * Other keyboards mostly follow it, but none has to.
 */
internal fun keyboardFor(input: FieldInput, secret: Boolean): KeyboardOptions {
    val type = when {
        secret && input == FieldInput.Digits -> KeyboardType.NumberPassword
        secret -> KeyboardType.Password
        else -> when (input) {
            FieldInput.Prose -> return KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            FieldInput.Name -> return KeyboardOptions(capitalization = KeyboardCapitalization.Words)
            FieldInput.Search -> KeyboardType.Filter
            FieldInput.Email -> KeyboardType.Email
            FieldInput.WebAddress -> KeyboardType.Uri
            FieldInput.Phone -> KeyboardType.Phone
            FieldInput.Date -> KeyboardType.Date
            FieldInput.Digits -> KeyboardType.Number
        }
    }
    return KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = type,
    )
}

/**
 * [revealed] uncovers a secret and leaves it the password keyboard: an ordinary one would learn it.
 * [onDone] is the keyboard's key on a form's last field; without it the key goes to the next field.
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
    input: FieldInput = FieldInput.Prose,
    transform: VisualTransformation? = null,
    supporting: String? = null,
    error: Boolean = false,
    focus: FocusRequester? = null,
    onDone: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val own = remember { FocusRequester() }
    val cursor = focus ?: own
    val writing = remember { mutableStateOf(TextFieldValue(value)) }
    val colours = MaterialTheme.colorScheme

    val ring = when {
        error -> colours.error
        focused -> colours.primary
        else -> Color.Transparent
    }

    Column(modifier.fillMaxWidth().staysInSight(focused && singleLine)) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (singleLine) Metrics.Size.FIELD.dp else Metrics.Size.FIELD_MULTILINE.dp)
                .background(colours.surfaceContainerHigh, FieldShape)
                .border(
                    if (focused) Metrics.Stroke.FOCUS.dp else Metrics.Stroke.FIELD.dp,
                    ring,
                    FieldShape,
                )
                .touchWritesOn(cursor) { writing.value = value.endedByCursor() }
                .padding(start = 16.dp, end = if (trailing == null) 16.dp else 4.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NamedText(
                    label, value, onValueChange, focused, { focused = it },
                    // On the text, not the box: a 48dp trailing control would make the box taller than the others.
                    Modifier.weight(1f).padding(vertical = FieldPaddingVertical),
                    secret, revealed, singleLine, input, transform,
                    error = error,
                    errorText = supporting.takeIf { error },
                    focus = cursor,
                    writing = writing,
                    onDone = onDone,
                )
                if (trailing != null) {
                    CompositionLocalProvider(LocalContentColor provides colours.onSurfaceVariant) { trailing() }
                }
            }
        }
        if (supporting != null) {
            Text(
                supporting,
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 6.dp)
                    // Read out when it appears: it can arrive after the field was left.
                    .semantics { if (error) liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = if (error) colours.error else colours.onSurfaceVariant,
            )
        }
    }
}

/**
 * The part [PanelField] and [CardField] share. The name's line is always laid out, so a field keeps its
 * height; while it is empty and untouched, the name is drawn over both lines as the placeholder.
 */
@Composable
private fun NamedText(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    focused: Boolean,
    onFocus: (Boolean) -> Unit,
    modifier: Modifier,
    secret: Boolean,
    revealed: Boolean,
    singleLine: Boolean,
    input: FieldInput,
    transform: VisualTransformation?,
    focus: FocusRequester,
    writing: MutableState<TextFieldValue>,
    error: Boolean = false,
    errorText: String? = null,
    onDone: (() -> Unit)? = null,
    placeholder: String? = null,
) {
    val named = value.isNotEmpty() || focused
    val colours = MaterialTheme.colorScheme
    // A screen may keep another text than was typed, 04 for 4: the cursor then goes to its end.
    val used = LocalUse.current
    var typed by writing
    // Left, the field shows the start of its text again, not where the cursor had scrolled it.
    val shown = when {
        !focused -> TextFieldValue(value)
        typed.text == value -> typed
        else -> value.endedByCursor()
    }
    val laidOut = remember { arrayOfNulls<TextLayoutResult>(1) }
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        Column {
            Text(
                label,
                Modifier.then(if (named) Modifier else Modifier.alpha(0f).clearAndSetSemantics {}),
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    error -> colours.error
                    focused -> colours.primary
                    else -> colours.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicTextField(
                value = shown,
                onValueChange = {
                    used()
                    typed = it
                    if (it.text != value) onValueChange(it.text)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onFocusChanged { onFocus(it.isFocused) }
                    .semantics {
                        contentDescription = label
                        if (errorText != null) errorText(errorText)
                    },
                singleLine = singleLine,
                textStyle = when {
                    !secret -> MaterialTheme.typography.bodyLarge
                    revealed -> CodeStyle
                    else -> HiddenStyle
                }.copy(color = colours.onSurface),
                cursorBrush = SolidColor(colours.primary),
                // The mask comes first: a hidden secret stays hidden whatever [transform] is.
                visualTransformation = when {
                    secret && !revealed -> PasswordVisualTransformation(HiddenMark)
                    transform != null -> transform
                    else -> VisualTransformation.None
                },
                keyboardOptions = remember(input, secret, singleLine, onDone == null) {
                    keyboardFor(input, secret).copy(
                        imeAction = when {
                            !singleLine -> ImeAction.Default
                            onDone == null -> ImeAction.Next
                            else -> ImeAction.Done
                        },
                    )
                },
                keyboardActions = KeyboardActions(onDone = onDone?.let { done -> { done() } }),
                onTextLayout = { laidOut[0] = it },
                decorationBox = { field ->
                    Box(
                        Modifier.staysInSight(focused && !singleLine) { laidOut[0]?.lineAround(typed.selection.end) },
                        contentAlignment = Alignment.CenterStart,
                        propagateMinConstraints = true,
                    ) {
                        // Gives a secret's line the height of the other fields', hidden or shown.
                        if (secret) Text("", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge)
                        if (focused && value.isEmpty() && placeholder != null) {
                            Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colours.onSurfaceVariant)
                        }
                        field()
                    }
                },
            )
        }
        if (!named) {
            val over = with(LocalDensity.current) { MaterialTheme.typography.labelMedium.lineHeight.toDp() / 2 }
            Text(
                label,
                if (singleLine) {
                    Modifier.align(Alignment.CenterStart)
                } else {
                    Modifier.align(Alignment.TopStart).padding(top = over)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (error) colours.error else colours.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val FieldPaddingVertical = 8.dp

internal fun String.endedByCursor() = TextFieldValue(this, TextRange(length))

/**
 * A touch anywhere on this writes in [field], not only one on its text. [toTheEnd] puts the cursor after
 * the text (R-FLOW-29). No semantics: a screen reader is already told of the field itself.
 */
@Composable
internal fun Modifier.touchWritesOn(field: FocusRequester, toTheEnd: () -> Unit): Modifier {
    val keyboard = LocalSoftwareKeyboardController.current
    val moveCursor by rememberUpdatedState(toTheEnd)
    return pointerInput(field, keyboard) {
        detectTapGestures {
            moveCursor()
            field.requestFocus()
            // After Back has put the keyboard away the field still has focus, so focus alone would not bring it back.
            keyboard?.show()
        }
    }
}

/**
 * [PanelField] as a row of a [PanelCard]. Without a [glyph] its column stays empty, so that texts line up.
 * [error] is what stops a save, and is said in place of [supporting]. [placeholder] shows while the field is
 * empty and being typed into. [under] is drawn below the row; [modifier] is the row's alone.
 */
@Composable
fun CardField(
    glyph: String?,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    revealed: Boolean = false,
    singleLine: Boolean = true,
    minHeight: Dp = CardFieldHeight,
    input: FieldInput = FieldInput.Prose,
    transform: VisualTransformation? = null,
    supporting: String? = null,
    error: String? = null,
    focus: FocusRequester? = null,
    onDone: (() -> Unit)? = null,
    placeholder: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    under: @Composable () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val own = remember { FocusRequester() }
    val cursor = focus ?: own
    val writing = remember { mutableStateOf(TextFieldValue(value)) }
    val colours = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    // Level with the name and the first line.
    val glyphTop = with(LocalDensity.current) {
        Metrics.Space.S.dp + (type.labelMedium.lineHeight.toDp() + type.bodyLarge.lineHeight.toDp()) / 2 -
            (Metrics.Size.GLYPH / 2).dp
    }
    Column(
        Modifier
            .fillMaxWidth()
            .staysInSight(focused && singleLine)
            .background(if (focused) colours.primary.copy(alpha = FocusWash) else Color.Transparent),
    ) {
        Row(
            modifier
                .fillMaxWidth()
                .heightIn(min = minHeight)
                .touchWritesOn(cursor) { writing.value = value.endedByCursor() }
                .padding(start = Metrics.Space.M.dp, end = if (trailing == null) Metrics.Space.M.dp else 4.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
        ) {
            Box(
                Modifier
                    .width(Metrics.Size.GLYPH.dp)
                    .then(if (singleLine) Modifier else Modifier.padding(top = glyphTop)),
            ) {
                if (glyph != null) {
                    Glyph(
                        glyph,
                        label = null,
                        tint = when {
                            error != null -> colours.error
                            focused -> colours.primary
                            else -> colours.onSurfaceVariant
                        },
                    )
                }
            }
            Column(Modifier.weight(1f).padding(vertical = Metrics.Space.S.dp)) {
                NamedText(
                    label, value, onValueChange, focused, { focused = it },
                    Modifier.fillMaxWidth(),
                    secret, revealed, singleLine, input, transform,
                    error = error != null,
                    errorText = error,
                    focus = cursor,
                    writing = writing,
                    onDone = onDone,
                    placeholder = placeholder,
                )
                val remark = error ?: supporting
                if (remark != null) {
                    Text(
                        remark,
                        Modifier.padding(top = Metrics.Space.XXS.dp),
                        style = type.bodySmall,
                        color = if (error != null) colours.error else colours.onSurfaceVariant,
                    )
                }
            }
            if (trailing != null) {
                CompositionLocalProvider(LocalContentColor provides colours.onSurfaceVariant) {
                    Row(Modifier.then(if (singleLine) Modifier else Modifier.padding(top = Metrics.Space.XXS.dp))) {
                        trailing()
                    }
                }
            }
        }
        under()
    }
}

@Composable
fun CardFieldDivider() {
    PanelRowDivider(CardFieldInset)
}

/** Where a [CardField]'s text starts. */
val CardFieldInset: Dp = (Metrics.Space.M + Metrics.Size.GLYPH + Metrics.Space.M).dp

val CardFieldHeight: Dp = (Metrics.Size.FIELD + Metrics.Space.XS).dp

private const val FocusWash = 0.06f

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glyph: String? = null,
    /** Said in place of [text] while it is under way; the button takes no press meanwhile. */
    busy: String? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = Metrics.Size.FIELD.dp),
        enabled = enabled && busy == null,
        shape = ButtonShape,
        colors = if (busy != null) busyColours() else ButtonDefaults.buttonColors(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    ) { ButtonLabel(busy ?: text, glyph) }
}

/** Not grey: a busy button says what is under way, and is there to be read (R-ACCESS-11). */
@Composable
internal fun busyColours(
    container: Color = MaterialTheme.colorScheme.primary,
    content: Color = MaterialTheme.colorScheme.onPrimary,
) = ButtonDefaults.buttonColors(disabledContainerColor = container, disabledContentColor = content)

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glyph: String? = null,
    destructive: Boolean = false,
) {
    val colours = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = Metrics.Size.FIELD.dp),
        enabled = enabled,
        shape = ButtonShape,
        border = BorderStroke(Metrics.Stroke.HAIRLINE.dp, if (destructive) colours.error else colours.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (destructive) colours.error else colours.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    ) { ButtonLabel(text, glyph) }
}

@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: String? = null,
    enabled: Boolean = true,
) {
    TextButton(onClick = onClick, modifier = modifier, enabled = enabled, shape = ButtonShape) {
        ButtonLabel(text, glyph)
    }
}

/** At a large text size it takes a second line rather than lose its end (R-ACCESS-07). */
@Composable
internal fun ButtonLabel(text: String, glyph: String? = null) {
    if (glyph != null) {
        Glyph(glyph, label = null, size = Metrics.Size.GLYPH_INLINE)
        Spacer(Modifier.width(Metrics.Space.XS.dp))
    }
    // A wrapped text is as wide as it was allowed to be, which would leave the glyph at the button's edge.
    val laidOut = remember { arrayOfNulls<TextLayoutResult>(1) }
    Text(
        text,
        Modifier.layout { measurable, constraints ->
            val words = measurable.measure(constraints)
            // Not an earlier layout: a question about an intrinsic size lays nothing out.
            val lines = laidOut[0]?.takeIf { it.size.width == words.width }
            val margin = lines?.run { (0 until lineCount).minOf(::getLineLeft).toInt() } ?: 0
            layout(words.width - 2 * margin, words.height) { words.place(-margin, 0) }
        },
        style = MaterialTheme.typography.labelLarge,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { laidOut[0] = it },
    )
}

/** A null [selected] is a chip that does something and is neither on nor off. */
@Composable
fun CategoryChip(text: String, selected: Boolean?, onClick: () -> Unit) {
    val on = selected == true
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 36.dp)
            .clip(ChipShape)
            .background(if (on) colours.secondaryContainer else Color.Transparent)
            .border(
                Metrics.Stroke.HAIRLINE.dp,
                if (on) colours.secondaryContainer else colours.outlineVariant,
                ChipShape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (selected != null) this.selected = selected }
            .padding(start = if (on) 10.dp else 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on) {
            Glyph(Glyphs.DONE, label = null, size = 16, tint = colours.onSecondaryContainer)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (on) colours.onSecondaryContainer else colours.onSurfaceVariant,
        )
    }
}

@Composable
fun CategoryStripe(color: Color) {
    Box(
        Modifier
            .size(width = 3.dp, height = 28.dp)
            .background(color, RoundedCornerShape(2.dp))
    )
}

/** What may grow takes `Modifier.weight(1f)`, so that the controls beside it keep their width. */
@Composable
fun PanelRow(
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Metrics.Size.FIELD.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = Metrics.Space.M.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
    ) { content() }
}

@Composable
fun PanelEmptyState(
    glyph: String,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp, horizontal = Metrics.Space.XL.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
    ) {
        Box(
            Modifier
                .size(64.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(glyph, label = null, size = 28, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(Metrics.Space.XS.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(Metrics.Space.XS.dp))
            action()
        }
    }
}

@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .padding(start = Metrics.Space.M.dp, top = Metrics.Space.XS.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        action?.invoke()
    }
}

/** [inset] lines it up with the text inside a card; without it, it stays on the page's margin. */
@Composable
fun SectionFootnote(text: String, modifier: Modifier = Modifier, inset: Boolean = true) {
    Text(
        text,
        modifier = modifier.padding(horizontal = if (inset) Metrics.Space.M.dp else 0.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun VerticalSpacer(height: Int) {
    Box(Modifier.height(height.dp))
}
