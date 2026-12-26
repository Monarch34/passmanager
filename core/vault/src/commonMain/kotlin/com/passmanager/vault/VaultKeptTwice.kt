package com.passmanager.vault

import com.passmanager.format.PmVault
import com.passmanager.format.VaultDescriptor
import com.passmanager.format.VaultParse

/**
 * A vault's file and a second one with the same bytes, for when the first goes bad (ADR-0014 §5,
 * R-VAULT-19). Only opening a vault looks at the [copy]. Both are on one disk: this is no backup.
 */
public class VaultKeptTwice(private val main: VaultFileStore, private val copy: VaultFileStore) : VaultFileStore {

    override fun exists(): Boolean = main.exists() || copy.exists()

    override fun read(): ByteArray = main.read()

    /**
     * A copy the old passphrase opens is deleted first, or nothing is written: an interruption would
     * otherwise leave it beside the vault under the new one.
     */
    override fun write(bytes: ByteArray) {
        if (copy.exists() && !sameLock(copy.readOrNull(), bytes)) {
            copy.delete()
            check(!copy.exists()) { "the copy under the old passphrase could not be deleted" }
        }
        main.write(bytes)
        writeCopy(bytes)
    }

    /** The copy first, and nothing without it: a copy left alone would bring the vault back. */
    override fun delete() {
        copy.delete()
        if (!copy.exists()) main.delete()
    }

    override fun lock(timeoutMillis: Long): VaultLockAttempt = main.lock(timeoutMillis)

    /**
     * The copy, if it may be opened in place of [broken] (null: the main file could not be read). Null
     * when it is no different, or opens with another passphrase (R-VAULT-20).
     */
    internal fun inPlaceOf(broken: ByteArray?): ByteArray? = copy.readOrNull()?.takeUnless {
        it.contentEquals(broken) || (broken != null && sealed(broken) != null && !sameLock(broken, it))
    }

    /** Call under the lock. Does nothing if another session has written or deleted the vault since. */
    internal fun repair(broken: ByteArray?, good: ByteArray) {
        if (main.readOrNull().contentEquals(broken) && copy.readOrNull().contentEquals(good)) main.write(good)
    }

    /**
     * Whether [main] is the copy with only its version number damaged. A newer version would have
     * sealed it anew, and no two seals are the same.
     */
    internal fun onlyCalledNewer(main: ByteArray): Boolean {
        val other = copy.readOrNull() ?: return false
        return other.size == main.size && (VaultDescriptor.Size until main.size).all { main[it] == other[it] }
    }

    /** Without the lock it does nothing; the next unlock tries again. */
    internal fun renewCopy(bytes: ByteArray) {
        if (copy.readOrNull().contentEquals(bytes)) return
        try {
            val held = (lock(VaultSession.LockTimeoutMillis) as? VaultLockAttempt.Acquired)?.lock ?: return
            try {
                if (main.readOrNull().contentEquals(bytes)) writeCopy(bytes)
            } finally {
                held.release()
            }
        } catch (_: Exception) {
            // A disk that is full or failing. The vault is open without it.
        }
    }

    /** The vault is saved by now, so a failure here is not raised. But an older copy may not stay. */
    private fun writeCopy(bytes: ByteArray) {
        try {
            copy.write(bytes)
        } catch (_: Exception) {
            try {
                copy.delete()
            } catch (_: Exception) {
                // The next write, or the next unlock, tries again.
            }
        }
    }

    /** Whether one passphrase opens both. A new one changes salt and slots; damage hardly ever both. */
    private fun sameLock(one: ByteArray?, other: ByteArray): Boolean {
        val a = one?.let(::sealed) ?: return false
        val b = sealed(other) ?: return false
        return a.descriptor.salt.contentEquals(b.descriptor.salt) ||
            (a.slots.size == b.slots.size && a.slots.zip(b.slots).all { (x, y) -> x.body.contentEquals(y.body) })
    }

    private fun sealed(file: ByteArray): VaultParse.Sealed? = PmVault.parse(file) as? VaultParse.Sealed
}

/** Null when the file is not there or cannot be read. */
internal fun VaultFileStore.readOrNull(): ByteArray? = try {
    read()
} catch (_: Exception) {
    null
}
