package com.passmanager.desktop.safe.session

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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * What every feature of the safe reaches the open vault through, and the one place where its
 * work leaves the thread that draws (ADR-0005 L7). Argon2 takes a second and more on purpose, and
 * a save writes the whole vault; a window that stops repainting for either looks hung.
 *
 * [worker] does the work. Its results come back on [scope]'s thread, the only one that touches
 * this state. Tests pass an unconfined dispatcher for both, and everything happens in the call.
 */
class VaultAccess(
    val sessions: VaultSessionHolder,
    val scope: CoroutineScope,
    val worker: CoroutineDispatcher,
    val clock: () -> Long,
    /** The vault on disk is a different one: the safe locks. */
    private val onReplaced: () -> Unit,
) {
    /** What the safe said last. */
    val outcome = LastOutcome()

    /**
     * Set while a key is being derived, by whichever feature. One at a time: two Argon2 runs at
     * once would double the memory the runtime's ceiling was sized for.
     */
    var deriving by mutableStateOf(false)
        private set

    /**
     * One change at a time: the list each leaves is on screen before the next begins, so an older
     * list never takes the place of a newer one. A lock begins anew: what it cut
     * off holds up nothing in the next session.
     */
    private var turns = Mutex()

    /** The [VaultSessionHolder.ticket] of the session that found the vault replaced on disk. */
    private var replacedIn: Int? = null

    init {
        sessions.onLocked { turns = Mutex() }
    }

    /**
     * Changes the vault: [work] on the worker, then [done] with what it returned, or a sentence
     * saying why it was not done: [failed], unless the vault has a reason of its own.
     *
     * A safe that was locked meanwhile stays as the lock left it, so [done] doesn't happen then.
     * A change that failed is said all the same: silence would pass for a change that was made.
     */
    fun <T> change(failed: String, work: () -> T, settled: () -> Unit = {}, done: (T) -> Unit) {
        outcome.clear()
        start(failed, work, done, settled = settled, turn = turns, saidWhenLocked = true)
    }

    /** [change] for a file outside the vault, which no change of the vault's has to wait for. */
    fun <T> write(failed: String, work: () -> T, settled: () -> Unit = {}, done: (T) -> Unit) {
        outcome.clear()
        start(failed, work, done, settled = settled, saidWhenLocked = true)
    }

    /**
     * What a screen reads by itself. It takes nothing the safe said off the screen, and once the
     * safe is locked nobody is waiting for it. Cancelled, it shows nothing.
     */
    fun <T> read(failed: String, work: () -> T, done: (T) -> Unit): Job = start(failed, work, done)

    /**
     * Work that derives a key; nothing happens while another derivation is running. When the safe
     * was locked meanwhile, [dropped] hears of the result in place of [done], to erase what it
     * holds. One that [changes] the vault is said like a [change]. It is [inTurn] only when it leaves
     * another list: a change of the passphrase doesn't, and a save must not wait out its key.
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
        outcome.clear()
        val ended = {
            deriving = false
            settled()
        }
        start(failed, work, done, dropped, ended, turns.takeIf { inTurn }, saidWhenLocked = changes)
    }

    /** From work still under way: [block] on the window's thread, if the window is still there. */
    fun onScreen(block: () -> Unit) {
        scope.launch { block() }
    }

    private fun <T> start(
        failed: String,
        work: () -> T,
        done: (T) -> Unit,
        dropped: (T) -> Unit = {},
        settled: () -> Unit = {},
        turn: Mutex? = null,
        saidWhenLocked: Boolean = false,
    ): Job {
        val ticket = sessions.ticket()
        return scope.launch {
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
                        // The lock screen says the vault was replaced, and everything after failed for that.
                        if (open || (saidWhenLocked && ticket != replacedIn)) refused(it, failed)
                    }
            } finally {
                turn?.unlock()
            }
        }
    }

    /** Every failure but a cancellation: an import too big for the heap is an `Error`, and is said too. */
    private inline fun <T> attempt(work: () -> T): Result<T> = try {
        Result.success(work())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error)
    }

    /**
     * Says why something was refused, in this application's words (R-FLOW-11). An exception's own
     * message is written for a log and can name a path, so the owner reads one only when it is a
     * [Refusal], which was written for them.
     *
     * A vault replaced on disk has already locked its session (ADR-0006, ADR-0014 §2). The window
     * has followed it by now, so the sentence is read on the lock screen.
     */
    private fun refused(error: Throwable, sentence: String) {
        outcome.refuse(
            when (error) {
                is VaultRolledBack ->
                    "The safe on this computer was replaced by an older copy of itself. Nothing was written. Unlock it again."
                is VaultReplaced -> "The safe on this computer was replaced. Nothing was written. Unlock it again."
                is VaultBusy -> "The safe is busy in another window. Nothing was written. Try again in a moment."
                is Refusal -> error.message
                else -> sentence
            },
        )
    }
}

/** A refusal whose [message] is already the sentence the owner reads. */
class Refusal(override val message: String) : IllegalArgumentException(message)
