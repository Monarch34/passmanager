package com.passmanager.vault

/**
 * The in-process half of ADR-0006's two locks. Reentrant, so an operation that holds it can
 * call another that takes it.
 *
 * An interface and a factory rather than ADR-0006's `expect class`: an expect class is still a
 * beta feature, and its warning is an error in this module.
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
