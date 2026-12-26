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

/**
 * The grouped block the whole design is built from: a surface with a hairline edge.
 *
 * The edge is what separates a card from the canvas in the light theme, where white on
 * off-white is too little on its own; in the dark theme it is barely there and keeps the two
 * themes the same shape. The card clips its content, so a row's press ripple stops at the
 * rounded corner instead of spilling past it.
 */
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

/**
 * The line between two rows of a card. [inset] lines it up with the text of a row that starts
 * with a tile, so the tiles read as one column.
 */
@Composable
fun PanelRowDivider(inset: Dp = Metrics.Space.M.dp) {
    HorizontalDivider(
        Modifier.padding(start = inset),
        thickness = Metrics.Stroke.HAIRLINE.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/** Where a row's text starts when the row begins with a [CategoryTile]. */
val TileRowInset: Dp = (Metrics.Space.M + Metrics.Size.TILE + Metrics.Space.S).dp

/**
 * What a field holds, as far as the keyboard needs to know.
 *
 * The keyboard is another application. It sees every character typed on it, most keyboards
 * learn from what they see so as to offer it back later, and some keep what they learned in
 * an account of their own. What a field says about itself is all that decides whether a
 * username turns up in a suggestion strip, or a card number in a dictionary.
 *
 * An enum, and not a `KeyboardOptions` parameter on [PanelField], for two reasons. The
 * settings that matter — the keyboard's type, autocorrect, capitalisation — only make sense
 * together, and a caller handed them separately can get one of the three wrong. And a
 * caller handed `KeyboardOptions` could pass the default to a secret field and undo the one
 * promise that field makes. This way a call site says what the field is, and what that
 * means for the keyboard is decided once, in [keyboardFor].
 */
enum class FieldInput {
    /**
     * Titles, names, notes: ordinary writing, which autocorrect and capitals help. The price
     * is that the keyboard takes it for ordinary writing too and may learn from it, and
     * notes are also where recovery codes get kept. They stay prose because most of what
     * goes into them is. That is a trade, not an oversight.
     */
    Prose,

    /** The name of a person, a company or a bank: prose with a capital on every word. */
    Name,

    /** A term to find entries by, which is mostly a site or a username. */
    Search,

    /**
     * An e-mail address — and a username, which usually is one, and loses nothing on this
     * keyboard when it is not.
     */
    Email,

    WebAddress,

    Phone,

    /** A date written in digits, like a card's expiry: digits and the marks between them. */
    Date,

    /** Digits and nothing else: a card number, a security code. */
    Digits,
}

/**
 * The keyboard a field gets. Only [FieldInput.Prose] and [FieldInput.Name] get the ordinary one.
 *
 * A secret field is a password field to the keyboard **whatever** it holds, which is why
 * `secret` is looked at before [input] rather than merged with it. Everything else that is
 * not prose has autocorrect off and no capitals, because a corrected username is a wrong
 * username, and a type chosen for what the keyboard does with it, not only for its keys.
 *
 * Compose exposes neither of the platform's flags that say "do not suggest" or "do not
 * learn" outright (`TYPE_TEXT_FLAG_NO_SUGGESTIONS`, `IME_FLAG_NO_PERSONALIZED_LEARNING`), so
 * the type is the only lever there is. The platform's reference keyboard offers and learns
 * nothing in a password, e-mail, web address or filter field, and nothing in any keypad —
 * which is why a username is typed as an e-mail address and a search as a filter, and not
 * as plain text with autocorrect off, where suggestions would carry on.
 *
 * What is left is that all of this is convention. Other keyboards mostly follow the
 * reference one and none is obliged to, and a keyboard that simply records what is typed
 * on it is not something an application can defend against from inside a text field.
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
 * A filled text field whose label sits inside it.
 *
 * Built on [BasicTextField] rather than Material's text fields, whose outlined variant notches
 * its border for a floating label and whose filled variant draws an underline. Here the field
 * is a tinted rounded block; focus draws a ring in the accent and turns the label the same
 * colour, so the one field being typed into is the one thing on the form that is coloured.
 *
 * [secret] masks the value on screen and makes this a password field to the keyboard;
 * [input] says what is being typed, for everything else a keyboard does. See [FieldInput].
 *
 * [revealed] uncovers a secret's characters without changing anything else about the field.
 * The keyboard it asks for is deliberately not recalculated: a password field that becomes an
 * ordinary text field the moment an eye is tapped hands what is being typed to the keyboard's
 * suggestion and learning machinery, which is the one thing `keyboardFor` exists to avoid.
 *
 * [trailing] is drawn at the end of the value's line, inside the field — the eye, a generator,
 * nothing that is not about this field.
 *
 * [onDone] is what the keyboard's own key does on the last field of a form, and belongs to the
 * form's button. Without it the key moves on to the next field. [focus] lets a screen move the
 * cursor here, to the first field its button found missing.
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

    // The ring says where typing goes; red says what is wrong with what was typed. An error
    // keeps its colour while focused, so fixing it is done looking at the thing being fixed.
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
                    // The text's own and not the box's: a trailing control is 48dp by itself, and
                    // with the padding around that too such a field stood taller than the others.
                    Modifier.weight(1f).padding(vertical = FieldPaddingVertical),
                    secret, revealed, singleLine, input, transform,
                    error = error,
                    errorText = supporting.takeIf { error },
                    focus = cursor,
                    writing = writing,
                    onDone = onDone,
                )
                // A control in a field is about the field, so it is drawn in the field's quiet ink;
                // one that is an action of its own (the generator) passes its own colour.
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
                    // Said aloud when it appears: it can arrive after the field was left.
                    .semantics { if (error) liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = if (error) colours.error else colours.onSurfaceVariant,
            )
        }
    }
}

/**
 * A field's name above its value, the part [PanelField] and [CardField] share: what the keyboard
 * is told, how a secret is masked, and where the name goes while the field is empty.
 *
 * The name's line is always laid out, shown or not, so the field is one height whether it is
 * empty or being typed into, at every font size. Empty and untouched, the name is drawn over
 * both lines as the placeholder and never adds a line of its own; on a field of several lines
 * it sits over the name and the first line, where a one-line field has it, so an empty notes
 * field reads level with the fields beside it.
 *
 * Empty and untouched, the name is the placeholder; the moment there is something to read, or
 * somewhere to type, it moves up and becomes the field's name. [error] turns the name red, and
 * [errorText] is what a screen reader says is wrong.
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
    // A screen may keep another text than was typed, 04 for 4: the cursor then goes to its end,
    // since where it was counts in a text that is gone.
    var typed by writing
    // Left, the field goes back to the start of its text: a line longer than the field stayed
    // scrolled to where the cursor had been, and showed only its end.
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
                // A secret is shown in the letters its page shows it in, which tell I from l.
                textStyle = when {
                    !secret -> MaterialTheme.typography.bodyLarge
                    revealed -> CodeStyle
                    else -> HiddenStyle
                }.copy(color = colours.onSurface),
                cursorBrush = SolidColor(colours.primary),
                // A mask outranks a grouping: a value being kept back is kept back whatever shape
                // it would otherwise be drawn in.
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
                        // Of several lines, the one being written; a field of one line is brought into sight whole.
                        Modifier.staysInSight(focused && !singleLine) { laidOut[0]?.lineAround(typed.selection.end) },
                        contentAlignment = Alignment.CenterStart,
                        propagateMinConstraints = true,
                    ) {
                        // An empty line of what the other fields are written in: a secret's line is then
                        // as tall as theirs, and as tall hidden as shown.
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

// Above and below a field's two lines.
private val FieldPaddingVertical = 8.dp

/** This text with the cursor after it. */
internal fun String.endedByCursor() = TextFieldValue(this, TextRange(length))

/**
 * Makes the whole of a [field] a place to touch it by, as wide as it is drawn: the text alone left
 * its glyph and its padding dead, and what was typed next went into the field before. [toTheEnd]
 * puts the cursor after the text, to write on from there (R-FLOW-29).
 * Not a button to a screen reader, which is already told of the field itself.
 */
@Composable
internal fun Modifier.touchWritesOn(field: FocusRequester, toTheEnd: () -> Unit): Modifier {
    val keyboard = LocalSoftwareKeyboardController.current
    val moveCursor by rememberUpdatedState(toTheEnd)
    return pointerInput(field, keyboard) {
        detectTapGestures {
            moveCursor()
            field.requestFocus()
            // Back puts the keyboard away and leaves the cursor, and then focus alone brings nothing.
            keyboard?.show()
        }
    }
}

/**
 * One field of a form, drawn as a row of a [PanelCard] rather than as a box of its own: its
 * glyph in a column down the start, its name above its value, and the card as the frame. A form
 * is then a few cards, each holding the fields that belong together — a login's username,
 * password and address as one — with a hairline between rows ([CardFieldDivider]).
 *
 * The field being typed into is the one row in colour: its glyph and its name turn to the accent
 * and the row takes a faint wash of it. A row with no [glyph] keeps the empty column, so its text
 * stays in line with the rows around it.
 *
 * Everything else is [PanelField]'s: [secret], [revealed], [input], [transform], [onDone] and
 * [trailing] mean the same here. A field of several lines ([singleLine] false) grows with its text from one
 * row's height, or from [minHeight] when it is somewhere to write, like notes. [supporting] is a
 * sentence under the value that says something about it, without claiming it is wrong. [error]
 * is one that does: what the field still needs before the entry can be saved, in the error
 * colour, with the glyph and the name turned to it and said to a screen reader as an error.
 * [focus] lets a screen move the cursor here, to the first field a save found missing.
 * [placeholder] is how the value is written, shown while the field is empty and being typed into.
 * [under] is what else is the field's, across the row below it: how strong a password is, or what
 * may be put into the empty field. It takes the wash with the row; [modifier] is the row's alone.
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
    // On a field of several lines the glyph is level with the name and the first line, where the
    // placeholder is, rather than in the middle of a page of notes.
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
                // What is missing outranks a remark about the value: it is the one that stops a save.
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

/** The hairline between two [CardField] rows, starting where their text starts. */
@Composable
fun CardFieldDivider() {
    PanelRowDivider(CardFieldInset)
}

/** Where a [CardField]'s text starts: after the card's margin, the glyph and the gap beside it. */
val CardFieldInset: Dp = (Metrics.Space.M + Metrics.Size.GLYPH + Metrics.Space.M).dp

/** A one-line [CardField]: its name's line and its value's, with room above and below. */
val CardFieldHeight: Dp = (Metrics.Size.FIELD + Metrics.Space.XS).dp

// The accent over the card's surface behind the row being typed into: enough to find it at a
// glance, not enough to compete with the text on it.
private const val FocusWash = 0.06f

/**
 * The one action a screen or a form exists for. As tall as the fields above it, so a form does
 * not step down at the end.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glyph: String? = null,
    /** What is under way since it was pressed; it takes no press meanwhile. */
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

/** Grey is for a button that can't be used; one that says what is under way is there to be read (R-ACCESS-11). */
@Composable
internal fun busyColours(
    container: Color = MaterialTheme.colorScheme.primary,
    content: Color = MaterialTheme.colorScheme.onPrimary,
) = ButtonDefaults.buttonColors(disabledContainerColor = container, disabledContentColor = content)

/** An action beside or below the primary one: drawn as an outline, so it never competes with it. */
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

/** An action that belongs to a line of text or a section: no container, the accent's colour. */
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

/**
 * A button's words, after its glyph if it has one. At a large text size they take a second line
 * rather than lose their end (R-ACCESS-07); past two, what was typed into them is cut, as in
 * "Add “…”" for a long search.
 */
@Composable
internal fun ButtonLabel(text: String, glyph: String? = null) {
    if (glyph != null) {
        Glyph(glyph, label = null, size = Metrics.Size.GLYPH_INLINE)
        Spacer(Modifier.width(Metrics.Space.XS.dp))
    }
    // A text of two lines is as wide as it was allowed to be, which left the glyph at the button's edge.
    val laidOut = remember { arrayOfNulls<TextLayoutResult>(1) }
    Text(
        text,
        Modifier.layout { measurable, constraints ->
            val words = measurable.measure(constraints)
            // Not one laid out before: a question about an intrinsic size lays nothing out.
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

/**
 * One filter in the row above the list.
 *
 * A selected chip carries a tick as well as a tint. Colour alone is a poor way to say "this
 * one is on" — it is the first thing lost to a colour-blind eye, to a screen in sunlight, and
 * to a photograph in a bug report — and this row has no other state to read. Drawn 36dp tall;
 * the area that answers a finger is the full 48dp.
 *
 * A null [selected] is a chip that does something and is neither on nor off.
 */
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
            // The tick is drawn for the eye; this says the same to a screen reader.
            .semantics { if (selected != null) this.selected = selected }
            // Above and below as well: larger text takes a second line, and has to clear the border.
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

/**
 * The coloured mark that makes a row's kind readable before its text is.
 *
 * A 3dp bar inset from the row's edges rather than a full-height flush stripe: at list
 * density a flush stripe reads as a divider between rows instead of a property of one.
 */
@Composable
fun CategoryStripe(color: Color) {
    Box(
        Modifier
            .size(width = 3.dp, height = 28.dp)
            .background(color, RoundedCornerShape(2.dp))
    )
}

/**
 * One row of a [PanelCard].
 *
 * The content is laid out in the row's own scope so that the part that may grow — a title, a
 * value — can take `Modifier.weight(1f)` and leave the controls beside it the width they
 * need. Rows used to give their text a fixed share of the width instead, and a share that
 * suits one button does not suit two: on the password row the second button, Copy, was
 * squeezed to a column one letter wide on a large phone and off the row altogether on a
 * small one.
 */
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

/**
 * A screen with nothing on it, saying which kind of nothing it is.
 *
 * The two cases read alike in text and are not alike at all: a vault with nothing in it needs
 * a way to add, a search with no match needs a different search. The glyph is what tells them
 * apart before either sentence is read, and [action] is the way out when there is one.
 */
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

/**
 * The name of a group of rows, with room at its end for the one action the group has.
 *
 * Neutral rather than in the accent: the accent marks what can be pressed, and a title that
 * shares its colour reads as a link. Sentence case, not capitals: a label shouted by
 * `uppercase()` is read letter by letter by a screen reader and cannot be translated back.
 */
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
            // On the line the rows' own content starts on, so a group reads as one column from
            // its heading down to its footnote.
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

/**
 * A sentence under a group that says what it means, when the group cannot say it itself.
 * [inset] lines it up with the text inside a card; under anything that sits on the page's own
 * margin, it stays on that margin.
 */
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
