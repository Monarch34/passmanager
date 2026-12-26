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
 * Scrolls this, or the [part] of it that matters, clear of the keyboard while it is [written], and again
 * when it grows (R-FLOW-40). By itself a page follows only the field, not the sentence under it.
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
            // Each step of the keyboard starts this again, so only the last one gets past here.
            repeat(2) { withFrameNanos {} }
            place.bringIntoView(sought())
        }
    }
    return bringIntoViewRequester(place).onSizeChanged { height = it.height }
}

/** The line [cursor] is on, with half a line to spare above and below. */
internal fun TextLayoutResult.lineAround(cursor: Int): Rect =
    getCursorRect(cursor.coerceIn(0, layoutInput.text.length)).let { it.inflate(it.height / 2) }
