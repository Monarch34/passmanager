package com.passmanager.vault

import com.passmanager.format.PmVault
import com.passmanager.format.VaultDescriptor
import com.passmanager.format.VaultParse

/**
 * A vault's file with a second one beside it, the same bytes, for the day the first goes bad
 * (ADR-0014 §5, R-VAULT-19). To a session it is one file, the [main] one; only opening a vault
 * ever looks at the [copy].
 *
 * It is on the same disk, so it is no backup: what loses the phone loses both.
 */
public class VaultKeptTwice(private val main: VaultFileStore, private val copy: VaultFileStore) : VaultFileStore {

    override fun exists(): Boolean = main.exists() || copy.exists()

    override fun read(): ByteArray = main.read()

    /**
     * A copy that another passphrase opens goes first, and nothing is written if it will not: cut
     * short in between, this would leave it beside a vault that no longer takes that passphrase.
     */
    override fun write(bytes: ByteArray) {
        if (copy.exists() && !sameLock(copy.readOrNull(), bytes)) {
            copy.delete()
            check(!copy.exists()) { "the copy under the old passphrase could not be deleted" }
        }
        main.write(bytes)
        writeCopy(bytes)
    }

    /** The copy first, and nothing without it: one left alone would be the vault, back again. */
    override fun delete() {
        copy.delete()
        if (!copy.exists()) main.delete()
    }

    override fun lock(timeoutMillis: Long): VaultLockAttempt = main.lock(timeoutMillis)

    /**
     * What may be opened in place of [broken], the main file as it was read, null when it could not
     * be. Nothing when the copy is no different, or is another passphrase's (R-VAULT-20): an
     * application from before there were copies may have changed it.
     */
    internal fun inPlaceOf(broken: ByteArray?): ByteArray? = copy.readOrNull()?.takeUnless {
        it.contentEquals(broken) || (broken != null && sealed(broken) != null && !sameLock(broken, it))
    }

    /**
     * Puts [good], the copy, in the place of [broken], unless another session has written or
     * deleted the vault since. Under the lock.
     */
    internal fun repair(broken: ByteArray?, good: ByteArray) {
        if (main.readOrNull().contentEquals(broken) && copy.readOrNull().contentEquals(good)) main.write(good)
    }

    /**
     * Whether [main], which calls itself a newer version's, is the copy with a damaged version
     * number. A newer version would have sealed it anew, and no two seals are the same.
     */
    internal fun onlyCalledNewer(main: ByteArray): Boolean {
        val other = copy.readOrNull() ?: return false
        return other.size == main.size && (VaultDescriptor.Size until main.size).all { main[it] == other[it] }
    }

    /**
     * Brings the copy up to [bytes], which the main file was opened from. Under the file's lock, or
     * not at all: the next unlock finds the same thing to do.
     */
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

    /** The vault is saved by now, so a copy that cannot be is not worth failing for. An older one may not stay. */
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

    /**
     * Whether one passphrase opens both. A new one changes the salt and what is wrapped under it,
     * damage hardly ever both.
     */
    private fun sameLock(one: ByteArray?, other: ByteArray): Boolean {
        val a = one?.let(::sealed) ?: return false
        val b = sealed(other) ?: return false
        return a.descriptor.salt.contentEquals(b.descriptor.salt) ||
            (a.slots.size == b.slots.size && a.slots.zip(b.slots).all { (x, y) -> x.body.contentEquals(y.body) })
    }

    private fun sealed(file: ByteArray): VaultParse.Sealed? = PmVault.parse(file) as? VaultParse.Sealed
}

/** A file that is not there, or that the disk will not give back, is null. */
internal fun VaultFileStore.readOrNull(): ByteArray? = try {
    read()
} catch (_: Exception) {
    null
}
