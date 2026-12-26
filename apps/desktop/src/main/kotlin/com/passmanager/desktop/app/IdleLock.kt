package com.passmanager.desktop.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay

/**
 * When the person last touched the application.
 *
 * Fed by the window's pointer and key events and read by [IdleLock]. Nanoseconds from the
 * monotonic clock, so a wall-clock jump — a laptop waking from sleep — cannot make a minute of
 * absence look like none.
 */
class ActivityMonitor(private val now: () -> Long = System::nanoTime) {

    @Volatile
    private var lastActivityNanos: Long = now()

    fun touch() {
        lastActivityNanos = now()
    }

    fun idleSeconds(): Long = (now() - lastActivityNanos) / 1_000_000_000L
}

/**
 * Locks the vault after [minutes] of no activity. Zero disables it.
 *
 * Polled once a second rather than scheduled from the last event, because a scheduled timer
 * has to be cancelled and re-armed on every mouse move and a poll does not; a second's
 * imprecision on a five-minute timeout costs nothing.
 */
@Composable
fun IdleLock(monitor: ActivityMonitor, minutes: Int, enabled: Boolean, onIdle: () -> Unit) {
    LaunchedEffect(minutes, enabled) {
        if (minutes <= 0 || !enabled) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            if (monitor.idleSeconds() >= minutes * 60L) {
                onIdle()
                monitor.touch()
            }
        }
    }
}
