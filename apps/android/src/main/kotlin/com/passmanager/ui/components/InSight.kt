package com.passmanager.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import kotlinx.coroutines.flow.collectLatest

/**
 * Scrolls what is being [written] clear of the keyboard, once that has come to rest (R-FLOW-40).
 *
 * A page follows the field that has the cursor by itself, but only one that was whole on it: the
 * sentence under a field stayed behind the keyboard, and so did the line touched in a note longer
 * than the screen. This asks for all it is put on, or for the [part] of it that matters, and again
 * when it grows, by the sentence that says what is wrong with it.
 */
@Composable
internal fun Modifier.staysInSight(written: Boolean, part: () -> Rect? = { null }): Modifier {
    val place = remember { BringIntoViewRequester() }
    var height by remember { mutableIntStateOf(0) }
    val sought by rememberUpdatedState(part)
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(written) {
        if (!written) return@LaunchedEffect
        snapshotFlow { keyboard.getBottom(density) to height }.collectLatest {
            // Every step the keyboard takes starts this again, so only the last one gets past here.
            repeat(2) { withFrameNanos {} }
            place.bringIntoView(sought())
        }
    }
    return bringIntoViewRequester(place).onSizeChanged { height = it.height }
}

/** The line the character at [cursor] is on, with half a line to spare above and below it. */
internal fun TextLayoutResult.lineAround(cursor: Int): Rect =
    getCursorRect(cursor.coerceIn(0, layoutInput.text.length)).let { it.inflate(it.height / 2) }
