package com.passmanager.desktop.safe.unlock

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.desktop.safe.session.VaultAccess
import com.passmanager.vault.UnlockResult

/**
 * Creating the safe, opening it, and starting over. What a derivation produces is handed to the
 * session holder, which keeps it.
 */
class UnlockModel(
    private val access: VaultAccess,
    private val kdf: Argon2Parameters,
    private val onOpened: () -> Unit,
    /** The vault may have come or gone, and is not open: whether there is one is asked of the disk again. */
    private val onClosed: () -> Unit,
) {
    private val sessions = access.sessions

    /** The screen says so, and takes no second passphrase meanwhile. */
    val busy: Boolean get() = access.deriving

    val failure: String? get() = access.outcome.failure

    /**
     * An older copy of the vault than this machine last opened, opened by the passphrase and
     * waiting for the owner to say whether to use it (ADR-0014 §3, R-VAULT-14). Nothing is
     * written while it waits; a lock refuses it.
     */
    var olderCopy by mutableStateOf<UnlockResult.Older?>(null)
        private set

    init {
        sessions.onLocked(::keepOlderCopyLocked)
    }

    fun create(passphrase: String) = access.derive(
        failed = "The safe couldn't be created. Check that the disk has free space, then try again.",
        work = { Secret.ofUtf8(passphrase).use { sessions.create(it, kdf) } },
        changes = true,
        dropped = {
            letGo(it)
            onClosed()
        },
        done = ::answer,
    )

    fun unlock(passphrase: String) = access.derive(
        failed = "The safe couldn't be opened. Try again.",
        work = { Secret.ofUtf8(passphrase).use(sessions::unlock) },
        dropped = ::letGo,
        done = ::answer,
    )

    /** Opens the older copy the owner chose: this machine remembers it as the newest now. */
    fun openOlderCopy() {
        val older = olderCopy ?: return
        olderCopy = null
        access.derive(
            failed = "The safe couldn't be opened. Try again.",
            work = { UnlockResult.Unlocked(older.open()) },
            dropped = ::letGo,
            done = ::answer,
        )
    }

    /** Leaves the older copy locked; nothing was written. */
    fun keepOlderCopyLocked() {
        olderCopy?.keepLocked()
        olderCopy = null
    }

    /**
     * Deletes the vault, which is the only honest answer to a forgotten passphrase: nothing
     * here can open one without its key.
     */
    fun startOver() {
        access.outcome.clear()
        sessions.destroy()
        if (sessions.vaultExists) {
            access.outcome.refuse("The safe couldn't be deleted. Close other programs that may be using its files, then try again.")
        }
        onClosed()
    }

    private fun answer(result: UnlockResult) {
        when (result) {
            is UnlockResult.Unlocked -> if (sessions.open(result, sessions.ticket())) onOpened()
            is UnlockResult.Older -> olderCopy = result
            // Wrong passphrase and a tampered file are one outcome, and saying so is the
            // point: claiming to know which would tell an attacker whether their forgery
            // was structurally correct.
            UnlockResult.WrongPassphrase -> access.outcome.refuse("That passphrase doesn't open this safe.")
            // Where and how it is damaged is the parser's, for a log; the owner can do nothing
            // with a byte offset.
            is UnlockResult.Damaged -> access.outcome.refuse("The safe's file is damaged, so it can't be opened.")
            is UnlockResult.Unsupported ->
                access.outcome.refuse("This safe was written by a newer version of PassManager. Update the app to open it.")
            UnlockResult.NotAVault -> access.outcome.refuse("The safe's file isn't a PassManager vault.")
            UnlockResult.NoVault -> onClosed()
        }
    }

    /** What arrived after a lock keeps no key. */
    private fun letGo(result: UnlockResult) {
        when (result) {
            is UnlockResult.Unlocked -> result.session.lock()
            is UnlockResult.Older -> result.keepLocked()
            else -> Unit
        }
    }
}
