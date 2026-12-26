package com.passmanager.desktop.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.passmanager.desktop.data.steadyMillis
import kotlinx.coroutines.delay

/** How long the person has been away from the window. */
class ActivityMonitor(private val now: () -> Long = ::steadyMillis) {
    private var touchedAt = now()
    private var longest = 0L

    fun touch() {
        val at = now()
        longest = maxOf(longest, at - touchedAt)
        touchedAt = at
    }

    /** The longest absence since the last call, one that a touch has ended included: a key press wakes a computer. */
    fun takeAbsenceMillis(): Long = maxOf(longest, now() - touchedAt).also { longest = 0 }
}

/** Calls [onIdle] after [minutes] without activity; zero turns it off. */
@Composable
fun IdleLock(monitor: ActivityMonitor, minutes: Int, enabled: Boolean, onIdle: () -> Unit) {
    LaunchedEffect(minutes, enabled) {
        if (minutes <= 0 || !enabled) return@LaunchedEffect
        // An absence that ended before there was anything to lock.
        monitor.takeAbsenceMillis()
        while (true) {
            delay(1_000L)
            if (monitor.takeAbsenceMillis() >= minutes * 60_000L) {
                onIdle()
                monitor.touch()
                monitor.takeAbsenceMillis()
            }
        }
    }
}
