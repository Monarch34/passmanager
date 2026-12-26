package com.passmanager.vault

/**
 * Where the vault's bytes live. The one thing about a vault that cannot be shared.
 *
 * Everything else in this module — what is in the vault, how it is searched, what a save
 * does — is the same on every platform. Reading and writing a file is not: Android has a
 * files directory and iOS has Application Support, and each has its own idea of an atomic
 * replacement and of what "protected while locked" means. So that, and only that, is a port.
 *
 * A free-space check is deliberately absent: it races anything else on the disk while giving
 * a worse guarantee than simply failing the write.
 *
 * **Implementations must replace atomically.** [write] either leaves the previous vault
 * intact or installs the new one; it never leaves a partial file. A password manager that
 * loses everything usually does it here. Each write goes to a temporary name of its own, so
 * two writers can never move each other's half-written file into place, even if one of them
 * skipped [lock] (ADR-0006 §4, R-VAULT-08).
 */
public interface VaultFileStore {
    public fun exists(): Boolean

    /** Throws if there is nothing to read. Callers check [exists] first. */
    public fun read(): ByteArray

    public fun write(bytes: ByteArray)

    public fun delete()

    /**
     * Waits until no other holder has this vault, at most [timeoutMillis]: another session in
     * this process, or another process. Not reentrant; a holder that asks twice waits for
     * itself.
     *
     * While the lock is held no other writer can be mid-write, so an implementation removes
     * the temporary files a crashed writer left behind here.
     */
    public fun lock(timeoutMillis: Long): VaultLockAttempt
}

/** A held vault lock. [release] once; the lock file itself stays, empty, for the next holder. */
public interface VaultFileLock {
    public fun release()
}

/**
 * The answer to [VaultFileStore.lock]. A result rather than an exception, because Swift
 * implements the port and cannot throw into a Kotlin interface method.
 */
public sealed interface VaultLockAttempt {
    public class Acquired(public val lock: VaultFileLock) : VaultLockAttempt

    /** Someone else held the vault for the whole wait. */
    public data object TimedOut : VaultLockAttempt
}

/**
 * Runs [block] while no other session writes, waiting its turn. For making and deleting a vault,
 * which go on even if the wait was in vain: neither has a use for what the other would write.
 */
internal inline fun <R> VaultFileStore.inTurn(block: () -> R): R {
    val held = try {
        (lock(VaultSession.LockTimeoutMillis) as? VaultLockAttempt.Acquired)?.lock
    } catch (_: Exception) {
        null // a disk that makes no lock file
    }
    try {
        return block()
    } finally {
        held?.release()
    }
}
