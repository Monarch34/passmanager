package com.passmanager.desktop.data

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * Milliseconds on a clock that nobody can set and that goes on while the computer sleeps. On Linux
 * `System.nanoTime` stands still then, and the kernel's uptime does not.
 */
class SteadyClock(private val uptime: () -> String?) {

    /** How far the uptime is ahead: a read that fails must not take the clock back by the time asleep. */
    @Volatile
    private var ahead = 0L

    fun millis(): Long {
        val awake = System.nanoTime() / 1_000_000
        // `42133.24 611224.16`: seconds since the start, then the processors' idle time.
        uptime()?.substringBefore(' ')?.toDoubleOrNull()?.let { ahead = (it * 1_000).toLong() - awake }
        return awake + ahead
    }
}

private val uptimeFile = Path.of("/proc/uptime").takeIf(Files::isReadable)

private val systemClock = SteadyClock {
    try {
        uptimeFile?.let(Files::readString)
    } catch (_: IOException) {
        null
    }
}

fun steadyMillis(): Long = systemClock.millis()
