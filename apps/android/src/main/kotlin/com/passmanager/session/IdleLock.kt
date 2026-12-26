package com.passmanager.session

import android.os.SystemClock
import com.passmanager.data.LockSetting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Calls [onIdle] once an open vault has not been used for as long as [setting] says. */
class IdleLock(
    private val setting: LockSetting,
    private val scope: CoroutineScope,
    /** Counts sleep too, and nobody can set it. */
    private val clockMillis: () -> Long = SystemClock::elapsedRealtime,
    /** The owner waits for the application, or for its file picker. */
    private val keepsWaiting: () -> Boolean,
    private val onIdle: () -> Unit,
) {
    private var usedAt = 0L
    private var watch: Job? = null

    /** At the last look the owner was waiting. */
    private var waited = false

    /** Comes too late once the time is over: the next look locks. A phone that slept looks only after it woke. */
    fun used() {
        if (watch != null && !isOver()) usedAt = clockMillis()
    }

    /** From the moment there is something to lock. */
    fun start() {
        stop()
        usedAt = clockMillis()
        waited = false
        watch = scope.launch {
            while (true) {
                delay(LookEveryMs)
                look()
            }
        }
    }

    fun look() {
        if (watch == null) return
        if (isOver()) {
            stop()
            return onIdle()
        }
        val waits = keepsWaiting()
        // The whole time again, for whoever got what they waited for.
        if (waited && !waits) usedAt = clockMillis()
        waited = waits
    }

    private fun isOver(): Boolean {
        val minutes = setting.minutes
        if (minutes == LockSetting.Never) return false
        val limit = if (waited || keepsWaiting()) maxOf(minutes, LongestWaitMinutes) else minutes
        return clockMillis() - usedAt >= limit * 60_000L
    }

    fun stop() {
        watch?.cancel()
        watch = null
    }
}

private const val LookEveryMs = 1_000L

/** A cloud that never hands its file over must not keep the vault open. */
private const val LongestWaitMinutes = 30
