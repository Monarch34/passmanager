package com.passmanager.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.vault.VaultBusy
import com.passmanager.vault.VaultReplaced
import com.passmanager.vault.VaultRolledBack
import com.passmanager.vault.VaultSessionHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * The way every feature reaches the open vault, and the one place where its work leaves the drawing thread
 * (ADR-0005 L7). What becomes of work the vault was locked during is decided here.
 */
class VaultAccess(
    val sessions: VaultSessionHolder,
    val failure: LastFailure,
    /** Lives as long as the activity's state, not a screen's. */
    private val scope: CoroutineScope,
    /** Never the thread that draws. */
    private val worker: CoroutineDispatcher,
    /** The vault on disk is a different one: the application locks. */
    private val onReplaced: () -> Unit,
    /** Says that a change was not made after a lock (R-FLOW-26). The default is read on the lock screen. */
    private val saidLate: (String) -> Unit = failure::say,
    /** Called after the failure's sentence, if it has one, was said. */
    private val onFailed: () -> Unit = {},
) {
    /** Across all features: two derivations at once would be two 64 MiB allocations. */
    var deriving by mutableStateOf(false)
        private set

    /** What the owner asked for and is under way: each says whether they still wait. New after a lock, as [turns] is. */
    private var awaited = ArrayList<() -> Boolean>()

    /** While true the owner is not away, however long they touch nothing. */
    val keepsWaiting: Boolean get() = awaitingPicker || awaited.any { it() }

    /**
     * One change at a time, so that an older list never takes the place of a newer one (R-FLOW-27). New
     * after a lock: what it cut off holds up nothing in the next session.
     */
    private var turns = Mutex()

    /** The [VaultSessionHolder.ticket] of the session that found the vault replaced on disk. */
    private var replacedIn: Int? = null

    init {
        sessions.onLocked {
            turns = Mutex()
            awaited = ArrayList()
            // The screen that waits for the picker is gone, and with it whoever would say that it closed.
            awaitingPicker = false
        }
    }

    /**
     * [work] on the worker, then [done], or a sentence saying why it was not done: [failed], unless there
     * is a reason of its own. After a lock [done] is not called, but a change that failed is still said, as
     * is one that by [wrote] changed nothing.
     */
    fun <T> change(
        failed: String,
        work: () -> T,
        settled: () -> Unit = {},
        wrote: (T) -> Boolean = { true },
        done: (T) -> Unit,
    ) {
        failure.clear()
        val dropped: (T) -> Unit = { result -> if (!wrote(result)) saidLate(failed) }
        start(failed, work, done, dropped, settled, turns, saidWhenLocked = true)
    }

    /** [change] for what leaves the list as it was: no change has to wait for it. */
    fun <T> write(failed: String, work: () -> T, settled: () -> Unit = {}, done: (T) -> Unit) {
        failure.clear()
        start(failed, work, done, settled = settled, saidWhenLocked = true)
    }

    /**
     * For what a screen reads. After a lock [dropped] gets the result in place of [done], to erase what it
     * holds. [failed] is null when the owner asked for nothing. [inTurn] for the vault's own list, which must
     * not be older than a change already shown. [awaited] says as long as it runs whether the owner waits for it,
     * as for a file a cloud hands over.
     */
    fun <T> read(
        failed: String?,
        work: () -> T,
        dropped: (T) -> Unit = {},
        inTurn: Boolean = false,
        awaited: () -> Boolean = { false },
        settled: () -> Unit = {},
        done: (T) -> Unit,
    ): Job = start(failed, work, done, dropped, settled, turns.takeIf { inTurn }, cancellable = true, waits = awaited)

    /**
     * Does nothing while another derivation is running. [dropped] is as in [read]; one that [changes] the
     * vault is said like a [change]. [inTurn] only when it leaves another list: a save must not wait out
     * the key of a new passphrase.
     */
    fun <T> derive(
        failed: String,
        work: () -> T,
        changes: Boolean = false,
        inTurn: Boolean = false,
        dropped: (T) -> Unit = {},
        settled: () -> Unit = {},
        done: (T) -> Unit,
    ) {
        if (deriving) return
        deriving = true
        failure.clear()
        val ended = {
            deriving = false
            settled()
        }
        start(failed, work, done, dropped, ended, turns.takeIf { inTurn }, saidWhenLocked = changes)
    }

    fun onScreen(block: () -> Unit) {
        scope.launch { block() }
    }

    private fun <T> start(
        failed: String?,
        work: () -> T,
        done: (T) -> Unit,
        dropped: (T) -> Unit = {},
        settled: () -> Unit = {},
        turn: Mutex? = null,
        saidWhenLocked: Boolean = false,
        cancellable: Boolean = false,
        waits: () -> Boolean = { true },
    ): Job {
        val ticket = sessions.ticket()
        val waiting = awaited
        val inTurn = suspend {
            turn?.lock()
            try {
                val result = attempt { withContext(worker) { work() } }
                settled()
                val open = ticket == sessions.ticket()
                result
                    .onSuccess { if (open) done(it) else dropped(it) }
                    .onFailure {
                        if (open && it is VaultReplaced) {
                            replacedIn = ticket
                            onReplaced()
                        }
                        // After a replaced vault everything else fails for that, and it was said already.
                        if (open || (saidWhenLocked && ticket != replacedIn)) refused(it, failed, open)
                        if (open) onFailed()
                    }
            } finally {
                turn?.unlock()
            }
        }
        val run = suspend {
            waiting += waits
            try {
                inTurn()
            } finally {
                waiting -= waits
            }
        }
        // Not cancelled when the activity ends: a backup is written whole, and a key is erased.
        return scope.launch { if (cancellable) run() else withContext(NonCancellable) { run() } }
    }

    /** An `Error` too: an import can be too big for the heap. */
    private inline fun <T> attempt(work: () -> T): Result<T> = try {
        Result.success(work())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error)
    }

    /**
     * An exception's own message is written for a log and can name a path, so only a [Refusal]'s is shown
     * (R-FLOW-11).
     */
    private fun refused(error: Throwable, sentence: String?, open: Boolean) {
        val said = when (error) {
            is VaultRolledBack ->
                "The vault on this phone was replaced by an older copy of itself. Nothing was written. Unlock it again."
            is VaultReplaced -> "The vault on this phone was replaced. Nothing was written. Unlock it again."
            is VaultBusy -> "The vault is busy. Nothing was written. Try again in a moment."
            is Refusal -> error.message
            else -> sentence
        }
        when {
            said == null -> Unit
            open -> failure.say(said)
            else -> saidLate(said)
        }
    }

    /**
     * Set while this app's file picker is in front, which would otherwise lock the vault as it opens. The
     * vault stays open behind it until the result arrives.
     */
    var awaitingPicker: Boolean = false
        private set

    fun pickerOpened() {
        awaitingPicker = true
    }

    fun pickerClosed() {
        awaitingPicker = false
    }
}

/** A refusal whose [message] is already the sentence the owner reads. */
class Refusal(override val message: String) : IllegalArgumentException(message)
