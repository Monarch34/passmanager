package com.passmanager.vault

import java.util.concurrent.locks.ReentrantLock

internal actual fun newThreadLock(): ThreadLock = object : ThreadLock {
    private val lock = ReentrantLock()
    override fun lock() = lock.lock()
    override fun unlock() = lock.unlock()
}

internal actual fun pauseThread(millis: Long) = Thread.sleep(millis)
