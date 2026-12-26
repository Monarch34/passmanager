package com.passmanager.vault

import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSThread

internal actual fun newThreadLock(): ThreadLock = object : ThreadLock {
    private val lock = NSRecursiveLock()
    override fun lock() = lock.lock()
    override fun unlock() = lock.unlock()
}

internal actual fun pauseThread(millis: Long) = NSThread.sleepForTimeInterval(millis / 1000.0)
