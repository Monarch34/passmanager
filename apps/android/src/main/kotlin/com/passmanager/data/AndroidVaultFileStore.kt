package com.passmanager.data

import android.content.Context
import com.passmanager.vault.VaultFileLock
import com.passmanager.vault.VaultFileStore
import com.passmanager.vault.VaultKeptTwice
import com.passmanager.vault.VaultLockAttempt
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.security.SecureRandom

/**
 * The vault file, in the application's private storage.
 *
 * `filesDir` rather than external storage or a media directory: this is the application's
 * own state and nothing else on the device has any business reading it. The manifest already
 * excludes it from cloud backup and device transfer, so the only way a copy leaves this
 * phone is an export the user asked for.
 *
 * **The write is atomic and durable, in that order.** A password manager that loses
 * everything usually loses it to a torn write, so the new vault is written whole to a
 * temporary file, forced to the device, and only then renamed over the old one. A crash at
 * any point leaves either the previous vault or the new one.
 *
 * `AtomicFile` from the platform is deliberately not used: it renames, but it never syncs
 * the containing directory, so a rename can be lost to a power failure that the file's own
 * contents survived — leaving the vault at its previous version with no indication why.
 */
class AndroidVaultFileStore(context: Context, private val name: String = VaultName) : VaultFileStore {

    private val directory = context.filesDir
    private val file = File(directory, name)
    private val lockFile = File(directory, LockName)

    override fun exists(): Boolean = file.exists()

    override fun read(): ByteArray = file.readBytes()

    override fun write(bytes: ByteArray) {
        // A name of this write's own: two writers sharing one temporary file could each move
        // the other's half-written bytes into place (ADR-0006 P2).
        val temporary = File(directory, temporaryName())
        FileOutputStream(temporary).use { stream ->
            stream.write(bytes)
            // Ask for the bytes to reach the device, not merely the page cache.
            stream.fd.sync()
        }
        check(temporary.renameTo(file)) { "the vault could not be replaced" }
        syncDirectory(directory)
    }

    override fun delete() {
        file.delete()
        sweepTemporaries()
        syncDirectory(directory)
    }

    /**
     * `vault.lock`, held with an OS file lock that the OS drops if the process dies. A second
     * holder in this same process gets `OverlappingFileLockException` rather than a wait; that
     * counts as held.
     */
    override fun lock(timeoutMillis: Long): VaultLockAttempt {
        lockFile.createNewFile()
        val channel = FileChannel.open(lockFile.toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
        val deadline = System.nanoTime() + timeoutMillis * NanosPerMilli
        try {
            while (true) {
                val held = try {
                    channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    null
                }
                if (held != null) {
                    sweepTemporaries()
                    return VaultLockAttempt.Acquired(ChannelLock(held, channel))
                }
                if (System.nanoTime() >= deadline) {
                    channel.close()
                    return VaultLockAttempt.TimedOut
                }
                Thread.sleep(LockRetryMillis)
            }
        } catch (e: Exception) {
            // An I/O error or an interrupt while waiting: nothing is held, so nothing stays open.
            channel.close()
            throw e
        }
    }

    /** A writer that died mid-write leaves its temporary file; only the lock holder may remove it. */
    private fun sweepTemporaries() {
        directory.listFiles { _, name -> name.startsWith("${this.name}.") && name.endsWith(TemporarySuffix) }
            ?.forEach { it.delete() }
    }

    private class ChannelLock(private val held: FileLock, private val channel: FileChannel) : VaultFileLock {
        override fun release() {
            held.release()
            channel.close()
        }
    }

    /** `vault.pmvault.<16 hex>.writing`. */
    private fun temporaryName(): String {
        val id = ByteArray(TemporaryIdBytes).also(random::nextBytes)
        return name + "." + id.joinToString("") { "%02x".format(it) } + TemporarySuffix
    }

    private companion object {
        const val LockName = "vault.lock"
        const val TemporarySuffix = ".writing"
        const val LockRetryMillis = 10L
        const val NanosPerMilli = 1_000_000L
        const val TemporaryIdBytes = 8

        private val random = SecureRandom()
    }
}

/** The phone's vault: its file and the second one beside it (R-VAULT-19). */
fun vaultFiles(context: Context) =
    VaultKeptTwice(AndroidVaultFileStore(context), AndroidVaultFileStore(context, "$VaultName.copy"))

/** What begins with this and a dot is the vault's too: whoever holds its lock clears what a dead writer of either file left. */
private const val VaultName = "vault.pmvault"
