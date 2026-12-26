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
 * How every feature reaches the open vault. Work runs on [worker], because Argon2 and a save would freeze the window;
 * results come back on [scope]'s thread, the only one that touches this state.
 */
class VaultAccess(
    val sessions: VaultSessionHolder,
    val scope: CoroutineScope,
    val worker: CoroutineDispatcher,
    val clock: () -> Long,
    /** The vault on disk is a different one: the safe locks. */
    private val onReplaced: () -> Unit,
) {
    val outcome = LastOutcome()

    /** One derivation at a time: two Argon2 runs would need twice the memory the heap was sized for. */
    var deriving by mutableStateOf(false)
        private set

    /**
     * One change at a time, so that an older list never replaces a newer one on screen. A lock starts a new one: what it cut
     * off holds up nothing in the next session.
     */
    private var turns = Mutex()

    private var replacedIn: Int? = null

    init {
        sessions.onLocked { turns = Mutex() }
    }

    /**
     * [done] does not run if the safe was locked meanwhile. A failure is said even then, or silence would pass for success.
     * [failed] is said unless the vault has a reason of its own.
     */
    fun <T> change(failed: String, work: () -> T, settled: () -> Unit = {}, done: (T) -> Unit) {
        outcome.clear()
        start(failed, work, done, settled = settled, turn = turns, saidWhenLocked = true)
    }

    /** [change] for a file outside the vault, which waits for no other change. */
    fun <T> write(failed: String, work: () -> T, settled: () -> Unit = {}, done: (T) -> Unit) {
        outcome.clear()
        start(failed, work, done, settled = settled, saidWhenLocked = true)
    }

    /** What a screen reads by itself: it clears nothing the safe said, and is silent once the safe is locked. */
    fun <T> read(failed: String, work: () -> T, done: (T) -> Unit): Job = start(failed, work, done)

    /**
     * Does nothing while another derivation runs. If the safe was locked meanwhile, [dropped] gets the result instead of
     * [done], to erase what it holds. [changes]: a failure is said even after a lock. [inTurn] only for work that changes the
     * list: a save must not wait for a passphrase change's key.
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

    /** From running work: [block] on the window's thread. */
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
                        // The lock screen already says that the vault was replaced, which is why everything after it failed.
                        if (open || (saidWhenLocked && ticket != replacedIn)) refused(it, failed)
                    }
            } finally {
                turn?.unlock()
            }
        }
    }

    /** Catches `Error` too: an import can be too big for the heap. */
    private inline fun <T> attempt(work: () -> T): Result<T> = try {
        Result.success(work())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error)
    }

    /** An exception's own message is for a log and can name a path, so the owner reads it only from a [Refusal]. */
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

/** Its [message] is written for the owner. */
class Refusal(override val message: String) : IllegalArgumentException(message)
