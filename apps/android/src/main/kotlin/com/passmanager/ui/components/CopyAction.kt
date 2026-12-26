package com.passmanager.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics

/**
 * Copies a value, and says so three ways.
 *
 * Copying is the one thing this application exists to do and, until now, the only way to tell
 * whether it had worked was to go and paste somewhere. So: the glyph becomes a tick for
 * [FeedbackMs], the phone buzzes once, and a line appears saying when the clipboard will be
 * emptied again — the number read from the [CopyTarget] itself, not written out here, because a
 * sentence that names a different interval from the one the alarm was set for is worse than no
 * sentence at all. A copy that is not a secret gets no line where the system shows copies
 * itself ([copyNotice]).
 *
 * The tick is state in the composable that shows it and nowhere else: it is about the tap, not
 * about the entry, and a value copied on one screen should not be marked as copied on another.
 *
 * [value] is read when the button is tapped, not when it is drawn: a secret becomes text only
 * when it is copied (ADR-0013).
 */
@Composable
fun CopyAction(
    what: String,
    value: () -> String,
    sensitive: Boolean,
    clipboard: CopyTarget,
    modifier: Modifier = Modifier,
    tint: Color? = null,
) {
    val copy = rememberCopy(what, value, sensitive, clipboard)
    IconAction(
        glyph = if (copy.done) Glyphs.DONE else Glyphs.COPY,
        label = "Copy $what",
        modifier = modifier,
        // On a card face the ink is the card's, not the screen's: a grey control on a coloured
        // card is the one thing on it that looks like it belongs to another application.
        tint = tint ?: if (copy.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        onClick = copy::run,
        size = Metrics.Size.GLYPH,
    )
}

/**
 * The same copy as [CopyAction], as a round button: for a place where the value is not on a row of
 * its own to sit beside, such as under a card. [text] is the word under it until it has copied, and
 * "Copied" for as long as the tick shows.
 */
@Composable
fun CopyRoundAction(
    text: String,
    what: String,
    value: () -> String,
    sensitive: Boolean,
    clipboard: CopyTarget,
    modifier: Modifier = Modifier,
) {
    val copy = rememberCopy(what, value, sensitive, clipboard)
    RoundAction(
        glyph = if (copy.done) Glyphs.DONE else Glyphs.COPY,
        text = if (copy.done) "Copied" else text,
        label = "Copy $what",
        onClick = copy::run,
        modifier = modifier,
    )
}

/** One tap's copy: what it does, and whether it has just done it. */
private class Copy(private val onRun: (Copy) -> Unit) {
    var done by mutableStateOf(false)

    fun run() = onRun(this)
}

@Composable
private fun rememberCopy(what: String, value: () -> String, sensitive: Boolean, clipboard: CopyTarget): Copy {
    val haptics = LocalHapticFeedback.current
    val notices = notices()
    val latest by rememberUpdatedState(value)
    val copy = remember(what, sensitive, clipboard, haptics, notices) {
        Copy { copy ->
            clipboard.copy(latest(), sensitive = sensitive)
            copy.done = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            notices.say(copyNotice(what, sensitive, clipboard.clearAfterSeconds, SystemShowsCopies))
        }
    }
    if (copy.done) {
        LaunchedEffect(copy) {
            kotlinx.coroutines.delay(FeedbackMs)
            copy.done = false
        }
    }
    return copy
}

/**
 * Where a copy goes, and how long a secret copied there stays. A screen gets one from its state
 * holder, which owns the platform's clipboard; the screen never touches the platform.
 */
class CopyTarget(val clearAfterSeconds: Int, private val write: (String, Boolean) -> Unit) {
    fun copy(value: String, sensitive: Boolean) = write(value, sensitive)
}

/**
 * The line shown after a copy, or null for none (R-CLIPBOARD-03).
 *
 * From Android 13 the system shows every copy itself, in a box at the bottom of the screen that
 * no application can style. A second box saying only "copied" stacked over it says the same
 * thing twice, in two colours. A secret's line stays: when the clipboard is emptied is ours to
 * say, and the system does not say it.
 */
internal fun copyNotice(
    what: String,
    sensitive: Boolean,
    clearAfterSeconds: Int,
    systemShowsCopies: Boolean,
): String? {
    val copied = "${what.replaceFirstChar { it.uppercase() }} copied."
    return when {
        // On a line of its own, or the notice broke the sentence wherever it ran out of room.
        sensitive -> "$copied\nThe clipboard clears in $clearAfterSeconds seconds."
        systemShowsCopies -> null
        else -> copied
    }
}

/** Long enough to be seen without being waited for. */
private const val FeedbackMs = 1_200L
