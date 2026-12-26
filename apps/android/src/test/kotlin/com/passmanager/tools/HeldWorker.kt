package com.passmanager.tools

import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import org.robolectric.shadows.ShadowLooper

/**
 * A thread that does nothing until the test says so: that is what a slow phone looks like from
 * the drawing thread.
 */
class HeldWorker : CoroutineDispatcher() {
    private val held = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) = held.addLast(block)

    /**
     * Does everything asked so far, and what that asks for in turn. [newestFirst] does it in the
     * order a scheduler with several threads is free to choose.
     */
    fun work(newestFirst: Boolean = false) {
        while (held.isNotEmpty()) (if (newestFirst) held.removeLast() else held.removeFirst()).run()
    }

    /** Only the last thing asked, while the rest is still under way; then the drawing thread hears of it. */
    fun runNewest() {
        held.removeLast().run()
        ShadowLooper.idleMainLooper()
    }

    /** [work], and then the drawing thread hears of it, and of what that led to. */
    fun runAll() {
        do {
            work()
            ShadowLooper.idleMainLooper()
        } while (held.isNotEmpty())
    }

    /** The worker's part alone, on a thread of its own; the drawing thread has not moved. */
    fun runWithoutDrawing() = thread { work() }.join()
}
