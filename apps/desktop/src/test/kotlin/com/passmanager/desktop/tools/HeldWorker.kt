package com.passmanager.desktop.tools

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable

/** A thread that does nothing until it is told to, for what happens while the vault is at work. */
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

    /** Only the last thing asked, while the rest is still under way. */
    fun workNewest() = held.removeLast().run()
}
