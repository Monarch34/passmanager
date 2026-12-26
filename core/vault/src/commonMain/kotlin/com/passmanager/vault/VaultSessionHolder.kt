package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import kotlin.concurrent.Volatile

/**
 * The only object that opens, holds and locks the [VaultSession] (ADR-0005 M2). Ask it for [session]
 * and keep no copy.
 *
 * [create], [unlock] and [unlockWithVaultKey] derive a key and belong off the drawing thread. [open]
 * adopts the result on the thread that owns this holder, unless the vault was locked in between.
 */
public class VaultSessionHolder(
    private val store: VaultFileStore,
    private val blobs: BlobFileStore,
    /** ADR-0014 §3. */
    private val freshness: FreshnessRecord,
) {
    /** Read from worker threads too. */
    @Volatile
    public var session: VaultSession? = null
        private set

    private var locks = 0

    private val lockListeners = mutableListOf<() -> Unit>()

    public val vaultExists: Boolean get() = store.exists()

    /** Take one before a derivation and hand it to [open]. */
    public fun ticket(): Int = locks

    public fun create(passphrase: Secret, cost: Argon2Parameters): UnlockResult.Unlocked =
        UnlockResult.Unlocked(Vault.create(store, blobs, passphrase, cost, freshness))

    public fun unlock(passphrase: Secret): UnlockResult = swept(Vault.unlock(store, blobs, passphrase, freshness))

    /** On [UnlockResult.Unlocked] or [UnlockResult.Older] the result owns [key]. */
    public fun unlockWithVaultKey(key: Secret): UnlockResult =
        swept(Vault.unlockWithVaultKey(store, blobs, key, freshness))

    /** Removes attachments an interrupted delete left. Here, because unlock runs off the drawing thread. */
    private fun swept(result: UnlockResult): UnlockResult {
        if (result is UnlockResult.Unlocked) {
            try {
                result.session.sweepOrphanedAttachments()
            } catch (_: Exception) {
                // Busy, or a file would not go; stores throw their own kinds. The next unlock sweeps again.
            }
        }
        return result
    }

    /** False, with the new session locked, if the vault was locked since [ticket]. */
    public fun open(result: UnlockResult, ticket: Int): Boolean {
        if (result !is UnlockResult.Unlocked) return false
        if (ticket != locks) {
            result.session.lock()
            return false
        }
        session = result.session
        return true
    }

    /** [listener] runs on every [lock], before the key goes. */
    public fun onLocked(listener: () -> Unit) {
        lockListeners += listener
    }

    public fun lock() {
        locks++
        lockListeners.forEach { it() }
        session?.lock()
        session = null
    }

    /** The caller must also remove any copy of the key in a platform keystore. */
    public fun destroy() {
        locks++
        session?.lock()
        session = null
        Vault.destroy(store, blobs)
    }
}
