package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import kotlin.concurrent.Volatile

/**
 * The one open vault (ADR-0005 M2): the only object that opens, holds and locks the
 * [VaultSession]. Everything else asks it for [session] and keeps no copy, so locking has one
 * place to forget the key. Every shell needs the same rule, so it lives here and not in one.
 *
 * Opening is two halves. The derivation ([create], [unlock], [unlockWithVaultKey]) is slow and
 * runs off the drawing thread; it opens nothing here. [open] then adopts what it produced, on
 * the thread that owns this holder — unless the vault was locked in between, in which case
 * the new session is closed instead: a lock must not be undone by work that was already in
 * flight.
 */
public class VaultSessionHolder(
    private val store: VaultFileStore,
    private val blobs: BlobFileStore,
    /** What this device remembers about each vault it opened (ADR-0014 §3). */
    private val freshness: FreshnessRecord,
) {
    /** Read from worker threads too: the vault work runs there. */
    @Volatile
    public var session: VaultSession? = null
        private set

    /** Counts locks, so a derivation can tell whether the vault it opened is still wanted. */
    private var locks = 0

    private val lockListeners = mutableListOf<() -> Unit>()

    public val vaultExists: Boolean get() = store.exists()

    /** Taken before a derivation starts and handed back to [open]. */
    public fun ticket(): Int = locks

    public fun create(passphrase: Secret, cost: Argon2Parameters): UnlockResult.Unlocked =
        UnlockResult.Unlocked(Vault.create(store, blobs, passphrase, cost, freshness))

    /** [UnlockResult.Older] when the vault is an older copy than this device last opened. */
    public fun unlock(passphrase: Secret): UnlockResult = swept(Vault.unlock(store, blobs, passphrase, freshness))

    /** On [UnlockResult.Unlocked] or [UnlockResult.Older] the result owns [key]. */
    public fun unlockWithVaultKey(key: Secret): UnlockResult =
        swept(Vault.unlockWithVaultKey(store, blobs, key, freshness))

    /**
     * Files left by a delete or an attachment that was interrupted are inert, but they are still
     * the user's data sitting on disk with nothing pointing at them. Cleared here, where the
     * unlock already runs off the thread that draws (R-FLOW-06).
     */
    private fun swept(result: UnlockResult): UnlockResult {
        if (result is UnlockResult.Unlocked) {
            try {
                result.session.sweepOrphanedAttachments()
            } catch (_: Exception) {
                // The vault was busy, or a file would not go; each platform's stores say that in an
                // exception of their own. The vault is open and whole without the sweep, and the next
                // unlock sweeps again.
            }
        }
        return result
    }

    /**
     * Adopts the session in [result] if the vault has not been locked since [ticket], and
     * says whether a vault is now open. A session that arrives too late is locked here.
     */
    public fun open(result: UnlockResult, ticket: Int): Boolean {
        if (result !is UnlockResult.Unlocked) return false
        if (ticket != locks) {
            result.session.lock()
            return false
        }
        session = result.session
        return true
    }

    /**
     * The `locked` event: [listener] runs on every [lock], before the key goes. What a feature
     * holds of an open vault — an export, a previewed import — is let go of there.
     */
    public fun onLocked(listener: () -> Unit) {
        lockListeners += listener
    }

    public fun lock() {
        locks++
        lockListeners.forEach { it() }
        session?.lock()
        session = null
    }

    /**
     * Deletes the vault and everything that belongs to it. Only the vault's own files: a key
     * held by the platform for a second way in is the caller's to remove.
     */
    public fun destroy() {
        locks++
        session?.lock()
        session = null
        Vault.destroy(store, blobs)
    }
}
