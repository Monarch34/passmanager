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

/** [value] is read when the button is tapped, not when it is drawn: a secret becomes text only when copied (ADR-0013). */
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
        tint = tint ?: if (copy.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        onClick = copy::run,
        size = Metrics.Size.GLYPH,
    )
}

/** [CopyAction] as a round button, with [text] under it. */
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

/** Where a copy goes, and how long a secret copied there stays. */
class CopyTarget(val clearAfterSeconds: Int, private val write: (String, Boolean) -> Unit) {
    fun copy(value: String, sensitive: Boolean) = write(value, sensitive)
}

/**
 * Null when the system shows the copy itself (Android 13 and later). A secret always has its line:
 * only we can say when the clipboard is emptied (R-CLIPBOARD-03).
 */
internal fun copyNotice(
    what: String,
    sensitive: Boolean,
    clearAfterSeconds: Int,
    systemShowsCopies: Boolean,
): String? {
    val copied = "${what.replaceFirstChar { it.uppercase() }} copied."
    return when {
        sensitive -> "$copied\nThe clipboard clears in $clearAfterSeconds seconds."
        systemShowsCopies -> null
        else -> copied
    }
}

private const val FeedbackMs = 1_200L
