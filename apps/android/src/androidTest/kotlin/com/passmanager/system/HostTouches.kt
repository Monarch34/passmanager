package com.passmanager.system

import android.os.SystemClock
import android.util.Log

private const val LogTag = "PM_E2E"
private const val TouchOn = "touch:on"
private const val TouchOff = "touch:off"
private const val SettleTimeMs = 3_000L

/**
 * Brackets [block] with logcat markers that tell the host watcher to send emulator finger touches,
 * then waits for any in-flight touch to settle before returning (ADR-0008 §4a).
 */
fun <T> withTouches(block: () -> T): T {
    Log.i(LogTag, TouchOn)
    return try {
        block()
    } finally {
        Log.i(LogTag, TouchOff)
        SystemClock.sleep(SettleTimeMs)
    }
}
