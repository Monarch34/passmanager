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
 * False while [question] has only just come up, then true: whether a yes to it counts yet.
 *
 * For a question that can come up under a finger already on its way down. The other end of the
 * link decides the moment of its two; those asked before a form is filled or a login is changed are
 * raised by the owner's own tap, and the second tap of a double tap can land on the yes. A button takes the answer as
 * `enabled`, so while it is dead it is still there, with its name, for a screen reader to find.
 * On a form, which nobody has to read before pressing, it keeps its looks and ignores the press.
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

/**
 * [inertWhile] a question is up, and to touches a moment longer: the second tap of a double tap on
 * its Cancel lands on whatever of this screen lay under it. Nothing looks different meanwhile. A
 * screen reader and a keyboard press what they name, so they do not wait.
 */
@Composable
internal fun Modifier.inertWhileAndJustAfter(covered: Boolean): Modifier {
    // A screen that nothing has covered yet answers at once.
    var wasCovered by remember { mutableStateOf(false) }
    if (covered) wasCovered = true
    val rested = rememberArmed(covered)
    val screen = inertWhile(covered)
    return if (wasCovered && !rested) screen.pointerInput(Unit) { swallowTouches() } else screen
}

/** Before anything under it hears of them. */
private suspend fun PointerInputScope.swallowTouches() = awaitPointerEventScope {
    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
}

/** Long enough for a glance to land on the question; short enough not to be felt as a wait. */
private const val ArmingDelayMs = 700L
