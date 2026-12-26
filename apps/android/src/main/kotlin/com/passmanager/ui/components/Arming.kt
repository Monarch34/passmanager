package com.passmanager.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay

/**
 * False while [question] has only just come up: the second tap of a double tap could land on its yes.
 * The button stays in place, disabled, for a screen reader to find.
 */
@Composable
internal fun rememberArmed(question: Any): Boolean {
    var armed by remember(question) { mutableStateOf(false) }
    LaunchedEffect(question) {
        delay(ArmingDelayMs)
        armed = true
    }
    return armed
}

/** [inertWhile], and deaf to touches a moment longer: the second tap of a double tap on Cancel would land here. */
@Composable
internal fun Modifier.inertWhileAndJustAfter(covered: Boolean): Modifier {
    // A screen that nothing has covered yet answers at once.
    var wasCovered by remember { mutableStateOf(false) }
    if (covered) wasCovered = true
    val rested = rememberArmed(covered)
    val screen = inertWhile(covered)
    return if (wasCovered && !rested) screen.pointerInput(Unit) { swallowTouches() } else screen
}

private suspend fun PointerInputScope.swallowTouches() = awaitPointerEventScope {
    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
}

private const val ArmingDelayMs = 700L
