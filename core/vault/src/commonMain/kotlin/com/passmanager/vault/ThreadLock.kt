package com.passmanager.vault

/**
 * The in-process half of ADR-0006's two locks. Must be reentrant.
 *
 * Not an `expect class`: that is still a beta feature, and its warning is an error here.
 */
internal interface ThreadLock {
    fun lock()
    fun unlock()
}

internal expect fun newThreadLock(): ThreadLock

internal expect fun pauseThread(millis: Long)

internal inline fun <R> ThreadLock.withLock(block: () -> R): R {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}
