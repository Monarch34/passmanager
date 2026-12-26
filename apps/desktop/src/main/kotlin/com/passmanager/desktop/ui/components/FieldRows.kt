package com.passmanager.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.asAwtTransferable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.theme.CodeStyle
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.SecretText
import java.awt.datatransfer.DataFlavor
import kotlinx.coroutines.delay

/**
 * One field of an open entry. A secret row holds the field itself, not its text: the text is made
 * when the row is shown or copied, so an entry opened and left masked leaves none (ADR-0013).
 */
class FieldRow private constructor(
    val label: String,
    private val plain: String,
    private val hidden: SecretText?,
    /** What of the stored text is the value: what is copied. */
    private val read: (String) -> String,
    /** How the value is drawn, when that is not how it is copied. */
    private val drawnAs: (String) -> String,
) {
    constructor(label: String, value: String) : this(label, value, null, { it }, { it })

    constructor(label: String, value: SecretText, read: (String) -> String = { it }, drawnAs: (String) -> String = { it }) :
        this(label, "", value, read, drawnAs)

    val secret: Boolean get() = hidden != null
    val isEmpty: Boolean get() = hidden?.isEmpty ?: plain.isEmpty()

    /**
     * Whether the entry it belongs to was locked or left, and the field erased with it. A press can
     * come between that and the drawing without the row: it finds the row empty.
     */
    internal val isGone: Boolean get() = hidden?.isDestroyed == true

    fun value(): String = if (isGone) "" else hidden?.reveal(read) ?: plain
    internal fun drawn(): String = drawnAs(value())
}

/** A card's number: copied as its digits, drawn in the groups it is printed in. */
fun cardNumberRow(number: SecretText): FieldRow =
    FieldRow("Number", number, CardNumber::withoutSeparators) { if (it.all(Char::isDigit)) CardNumber.spaced(it) else it }

/** A [stored] expiry as the card has it, MM/YY; what is no date is drawn as it is. */
fun expiryDrawn(stored: String): String =
    expiryStored(stored).let { if (CardNumber.isExpiry(it)) CardNumber.expiry(it) else it }

/**
 * A [stored] expiry as its four digits. The field took any text before, so an entry may hold
 * 12/2028, or something that is no date at all; that is given back as it is and not guessed at.
 */
internal fun expiryStored(stored: String): String =
    WrittenExpiry.matchEntire(stored.trim())?.destructured?.let { (month, year) -> month.padStart(2, '0') + year }
        ?.takeIf(CardNumber::isExpiry) ?: stored

private val WrittenExpiry = Regex("""(\d{1,2})\s*\D?\s*(?:20)?(\d{2})""")

/**
 * An entry's [fields], a row for each. Every secret starts hidden and every field can be copied:
 * [onCopy] hears the row, and its value or the part of it that was marked. [afterClick] is for a
 * screen whose keys belong elsewhere than to the button just clicked.
 */
@Composable
fun FieldCard(fields: List<FieldRow>, afterClick: () -> Unit = {}, onCopy: (FieldRow, String) -> Unit) {
    PanelCard {
        fields.forEachIndexed { index, field ->
            FieldLine(field, afterClick) { if (it.isNotEmpty()) onCopy(field, it) }
            if (index < fields.lastIndex) PanelRowDivider()
        }
    }
}

@Composable
private fun FieldLine(field: FieldRow, afterClick: () -> Unit, onCopy: (String) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    var long by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    val what = field.label.lowercase()

    PanelRow {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                field.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (field.secret && !shown) {
                MaskedValue()
            } else {
                val text = field.drawn()
                MarkableText(
                    text,
                    if (field.secret) CodeStyle else MaterialTheme.typography.bodyLarge,
                    if (long && !open) Modifier.fadedToTheBottom(LastLine) else Modifier,
                    maxLines = if (open) Int.MAX_VALUE else if ('\n' in text) LinesOfMany else LinesOfOne,
                    onCut = { if (!open) long = it },
                    onCopy,
                )
                // Its words, not its edge, stand under the value.
                if (long) QuietButton(if (open) "Show less" else "Show more", {
                    open = !open
                    afterClick()
                }, Modifier.offset(x = -Metrics.Space.S.dp))
            }
        }
        if (field.secret) {
            RevealToggle(shown, what) {
                shown = !shown
                afterClick()
            }
        }
        CopyAction(what) {
            onCopy(field.value())
            afterClick()
        }
    }
}

/**
 * A value kept back, as the phone draws it: the same dots whatever the value is, since its length is
 * most of what a guess needs (R-DESKTOP-40), and none of it made into text for them.
 */
@Composable
private fun MaskedValue() {
    Box(contentAlignment = Alignment.CenterStart) {
        // An empty line of the text they stand for, so that showing the value moves nothing (R-FLOW-34).
        Text("", style = CodeStyle)
        Row(horizontalArrangement = Arrangement.spacedBy(Metrics.Mask.GAP.dp)) {
            val colour = MaterialTheme.colorScheme.onSurface
            repeat(Metrics.Mask.DOTS) { Box(Modifier.size(Metrics.Mask.DOT.dp).background(colour, CircleShape)) }
        }
    }
}

/** Fades out over the last [part] of its height, whatever is behind it. */
private fun Modifier.fadedToTheBottom(part: Dp): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - part.toPx(), endY = size.height),
            blendMode = BlendMode.DstIn,
        )
    }

/**
 * Text that can be marked and copied with the keyboard, by way of [onCopy]: the toolkit's own copy
 * would leave a secret on the clipboard with nothing to take it back (R-CLIPBOARD-04).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MarkableText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    /** Whether [maxLines] cut some of it. */
    onCut: (Boolean) -> Unit = {},
    onCopy: (String) -> Unit,
) {
    val system = LocalClipboard.current
    val latest by rememberUpdatedState(onCopy)
    val clipboard = remember(system) {
        object : Clipboard by system {
            override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                val marked = clipEntry?.asAwtTransferable?.getTransferData(DataFlavor.stringFlavor) as? String
                if (marked != null) latest(marked)
            }
        }
    }
    CompositionLocalProvider(LocalClipboard provides clipboard) {
        SelectionContainer(modifier) {
            Text(text, style = style, maxLines = maxLines, onTextLayout = { onCut(it.hasVisualOverflow) })
        }
    }
}

/**
 * Copy, and say so where the pointer already is: the glyph turns into a tick for a moment. A
 * message somewhere else on the screen is a message read after the next copy.
 */
@Composable
fun CopyAction(what: String, onCopy: () -> Unit) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(CopiedShownMs)
            copied = false
        }
    }
    IconAction(
        if (copied) Glyphs.DONE else Glyphs.COPY,
        if (copied) "Copied" else "Copy $what",
        onClick = {
            onCopy()
            copied = true
        },
        tint = if (copied) MaterialTheme.colorScheme.primary else Color.Unspecified,
    )
}

private const val CopiedShownMs = 1_500L

/** What a field shows before it is opened: of a value on one line that had to wrap, and of one written on several. */
private const val LinesOfOne = 3
private const val LinesOfMany = 8
private val LastLine = 24.dp
