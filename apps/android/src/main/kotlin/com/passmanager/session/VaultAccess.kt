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
 * What every feature's state holder reaches the open vault through, and the one place where its
 * work leaves the thread that draws (ADR-0005 L7). What becomes of work the vault was locked
 * during is decided here, once, so no feature can forget to ask.
 */
class VaultAccess(
    val sessions: VaultSessionHolder,
    val failure: LastFailure,
    /** Lives as long as the activity's state, not a screen's. Results come back on its thread. */
    private val scope: CoroutineScope,
    /**
     * Where vault work runs: Argon2, crypto, files. Never the thread that draws (R-FLOW-06).
     * A test passes an immediate dispatcher, so a screen can be drawn from an open vault
     * without a scheduler in the way.
     */
    private val worker: CoroutineDispatcher,
    /** The vault on disk is a different one: the application locks. */
    private val onReplaced: () -> Unit,
    /**
     * Says that a change was not made after the vault was locked over it (R-FLOW-26). By itself on the
     * lock screen, which shows [failure]; what has no lock screen to come back to needs another place.
     */
    private val saidLate: (String) -> Unit = failure::say,
    /** Something failed while the vault is open. Its sentence, if it has one, is there by then. */
    private val onFailed: () -> Unit = {},
) {
    /**
     * Set while a key is being derived, by whichever feature. One at a time: two would be two
     * 64 MiB allocations, and for an unlock two answers to one question.
     */
    var deriving by mutableStateOf(false)
        private set

    /**
     * One change at a time: the list each leaves is on screen before the next begins, so an older
     * list never takes the place of a newer one (R-FLOW-27). A lock begins anew: what it cut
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
     * saying why it was not done: [failed], unless there is a reason of its own.
     *
     * A vault locked meanwhile stays as the lock left it, so [done] doesn't happen then. A change
     * that failed is said all the same (R-FLOW-26): silence would pass for a change that was made. So is
     * one that [wrote] nothing by what [work] returned, which otherwise is for [done] to answer.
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

    /** [change] for what leaves the list as it was, a file: no change of the vault's has to wait for it. */
    fun <T> write(failed: String, work: () -> T, settled: () -> Unit = {}, done: (T) -> Unit) {
        failure.clear()
        start(failed, work, done, settled = settled, saidWhenLocked = true)
    }

    /**
     * What a screen reads. It takes no failure off the screen, and once the vault is locked nobody
     * is waiting for it: [dropped] hears of the result in place of [done], to erase what it holds.
     * Null [failed] when the owner asked for nothing, so there is nothing to tell them.
     *
     * [inTurn] for the vault's own list, which must not be older than a change already shown.
     */
    fun <T> read(
        failed: String?,
        work: () -> T,
        dropped: (T) -> Unit = {},
        inTurn: Boolean = false,
        settled: () -> Unit = {},
        done: (T) -> Unit,
    ): Job = start(failed, work, done, dropped, settled, turns.takeIf { inTurn }, cancellable = true)

    /**
     * Work that derives a key; nothing happens while another derivation is running. When the vault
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
        failure.clear()
        val ended = {
            deriving = false
            settled()
        }
        start(failed, work, done, dropped, ended, turns.takeIf { inTurn }, saidWhenLocked = changes)
    }

    /** From work still under way: [block] on the drawing thread, if the activity is still there. */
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
    ): Job {
        val ticket = sessions.ticket()
        val run = suspend {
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
                        if (open || (saidWhenLocked && ticket != replacedIn)) refused(it, failed, open)
                        if (open) onFailed()
                    }
            } finally {
                turn?.unlock()
            }
        }
        // Seen through even when the activity ends first: a backup is written whole, and a key is erased.
        return scope.launch { if (cancellable) run() else withContext(NonCancellable) { run() } }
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
     * A vault replaced on disk has already locked its session. The application has followed it by
     * now, so the lock screen is where the sentence is read (R-VAULT-15), whichever screen the
     * change was started from.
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
     * Set while a system screen this app asked for is in front — the file picker.
     *
     * Leaving the app locks it, and launching the document picker stops the activity, so
     * without this the vault would lock the instant "Add attachment" was tapped and the file
     * would come back to a session that no longer exists. Attaching would have been
     * impossible rather than merely awkward.
     *
     * It is a real, narrow carve-out: if the user walks away while the picker is open, the
     * vault stays unlocked behind it. Cleared the moment the result arrives, so the window is
     * one file choice long.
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
