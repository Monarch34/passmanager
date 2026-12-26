package com.passmanager.vault

/**
 * The vault's file.
 *
 * [write] must replace atomically: the old vault or the new one, never a partial file. Each write
 * uses a temporary name of its own, so two writers cannot install each other's half-written file
 * (ADR-0006 §4, R-VAULT-08).
 */
public interface VaultFileStore {
    public fun exists(): Boolean

    /** Throws if there is nothing to read. */
    public fun read(): ByteArray

    public fun write(bytes: ByteArray)

    public fun delete()

    /**
     * Waits at most [timeoutMillis] for any other holder, in this process or another. Not reentrant.
     *
     * No one else can be mid-write while it is held, so an implementation removes a crashed writer's
     * temporary files here.
     */
    public fun lock(timeoutMillis: Long): VaultLockAttempt
}

/** [release] once. The empty lock file stays for the next holder. */
public interface VaultFileLock {
    public fun release()
}

/** Not an exception: Swift implements the port and cannot throw through a Kotlin interface. */
public sealed interface VaultLockAttempt {
    public class Acquired(public val lock: VaultFileLock) : VaultLockAttempt

    public data object TimedOut : VaultLockAttempt
}

/** For making and deleting a vault: [block] runs even if the lock could not be had. */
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
