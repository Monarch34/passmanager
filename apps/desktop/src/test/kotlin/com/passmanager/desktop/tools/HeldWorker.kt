package com.passmanager.desktop.tools

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable

/** Runs nothing until it is told to. */
class HeldWorker : CoroutineDispatcher() {
    private val held = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) = held.addLast(block)

    /** Runs everything asked so far and what that asks for in turn. [newestFirst]: an order several threads could produce. */
    fun work(newestFirst: Boolean = false) {
        while (held.isNotEmpty()) (if (newestFirst) held.removeLast() else held.removeFirst()).run()
    }

    /** Runs only the last thing asked. */
    fun workNewest() = held.removeLast().run()
}
