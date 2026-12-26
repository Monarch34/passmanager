package com.passmanager.desktop.safe.unlock

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.desktop.safe.session.VaultAccess
import com.passmanager.vault.UnlockResult

class UnlockModel(
    private val access: VaultAccess,
    private val kdf: Argon2Parameters,
    private val onOpened: () -> Unit,
    /** There may or may not be a vault now; the disk is asked again. */
    private val onClosed: () -> Unit,
) {
    private val sessions = access.sessions

    val busy: Boolean get() = access.deriving

    val failure: String? get() = access.outcome.failure

    /** Opened by the passphrase and waiting for the owner's answer. Nothing is written meanwhile; a lock refuses it. */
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

    /** This machine then remembers the older copy as the newest. */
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

    /** Nothing was written. */
    fun keepOlderCopyLocked() {
        olderCopy?.keepLocked()
        olderCopy = null
    }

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
            // A wrong passphrase and a tampered file are one answer: telling them apart would tell a forger that the file was sound.
            UnlockResult.WrongPassphrase -> access.outcome.refuse("That passphrase doesn't open this safe.")
            is UnlockResult.Damaged -> access.outcome.refuse("The safe's file is damaged, so it can't be opened.")
            is UnlockResult.Unsupported ->
                access.outcome.refuse("This safe was written by a newer version of PassManager. Update the app to open it.")
            UnlockResult.NotAVault -> access.outcome.refuse("The safe's file isn't a PassManager vault.")
            UnlockResult.NoVault -> onClosed()
        }
    }

    /** A result that arrives after a lock keeps no key. */
    private fun letGo(result: UnlockResult) {
        when (result) {
            is UnlockResult.Unlocked -> result.session.lock()
            is UnlockResult.Older -> result.keepLocked()
            else -> Unit
        }
    }
}
