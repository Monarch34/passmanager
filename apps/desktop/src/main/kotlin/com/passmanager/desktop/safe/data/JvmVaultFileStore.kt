package com.passmanager.desktop.safe.data

import com.passmanager.desktop.data.createOwnerOnly
import com.passmanager.desktop.data.createOwnerOnlyIfMissing
import com.passmanager.vault.VaultFileLock
import com.passmanager.vault.VaultFileStore
import com.passmanager.vault.VaultKeptTwice
import com.passmanager.vault.VaultLockAttempt
import java.io.File
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.SecureRandom

/**
 * The vault file, in the application's own data directory.
 *
 * **The write is atomic and durable, in that order.** A password manager that loses everything
 * usually loses it to a torn write, so the new vault is written whole to a temporary file,
 * forced to the disk, and only then moved over the old one with an atomic rename. A crash at
 * any point leaves either the previous vault or the new one, never a partial file.
 *
 * The directory entry is forced too. A rename can be lost to a power failure that the file's
 * own contents survived, which would leave the vault at its previous version with no
 * indication why. Windows cannot open a directory as a channel, so that step is best-effort
 * and its failure is swallowed: the vault has already been written and renamed by then, and
 * refusing the whole save because a durability hint was rejected would turn a weaker
 * guarantee into no save at all.
 *
 * Files are created owner-only (`rw-------`) where the filesystem has POSIX permissions. The
 * contents are sealed anyway; this keeps the file's existence and size from being another
 * user's business.
 */
class JvmVaultFileStore(directory: File, private val name: String = VaultName) : VaultFileStore {

    private val directory: File = directory.absoluteFile
    private val file = File(this.directory, name)
    private val lockFile = File(this.directory, LockName)

    override fun exists(): Boolean = file.isFile

    override fun read(): ByteArray = file.readBytes()

    override fun write(bytes: ByteArray) {
        directory.mkdirs()
        writeAtomically(File(directory, temporaryName()), file, bytes)
        syncDirectory(directory)
    }

    override fun delete() {
        file.delete()
        sweepTemporaries()
        syncDirectory(directory)
    }

    /**
     * `vault.lock`, held with an OS file lock that the OS drops if the process dies, so a crash
     * never leaves the vault locked. A second holder in this same process gets
     * `OverlappingFileLockException` from the JVM rather than a wait; that counts as held.
     */
    override fun lock(timeoutMillis: Long): VaultLockAttempt {
        directory.mkdirs()
        createOwnerOnlyIfMissing(lockFile)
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

    /** `vault.pmvault.<16 hex>.writing`: a writer's own name, so no other writer can replace it. */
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

/** The safe: its file and the second one beside it (R-VAULT-19). */
fun vaultFiles(directory: File) =
    VaultKeptTwice(JvmVaultFileStore(directory), JvmVaultFileStore(directory, "$VaultName.copy"))

/** What begins with this and a dot is the safe's too: whoever holds its lock clears what a dead writer of either file left. */
private const val VaultName = "vault.pmvault"

/**
 * The write protocol shared by the vault and the attachments: whole file to a temporary name,
 * forced to the device, then renamed over the destination.
 */
internal fun writeAtomically(temporary: File, destination: File, bytes: ByteArray) =
    writeAtomically(temporary, destination) { it.write(bytes) }

/** The same, for a file handed over a piece at a time. */
internal fun writeAtomically(temporary: File, destination: File, content: (OutputStream) -> Unit) {
    temporary.delete()
    createOwnerOnly(temporary)
    FileChannel.open(
        temporary.toPath(),
        StandardOpenOption.WRITE,
        StandardOpenOption.CREATE,
        StandardOpenOption.TRUNCATE_EXISTING,
    ).use { channel ->
        content(Channels.newOutputStream(channel))
        // Ask for the bytes to reach the device, not merely the page cache.
        channel.force(true)
    }
    try {
        Files.move(
            temporary.toPath(),
            destination.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    } catch (_: AtomicMoveNotSupportedException) {
        // A filesystem without atomic rename is not one worth protecting against a torn
        // write on, but the save should still happen.
        Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

/**
 * Forces the directory entry, so a rename survives a power failure and not just the file's
 * contents. Opening a directory for reading is allowed on Linux and macOS and refused on
 * Windows; either way a failure here changes nothing about the bytes already on disk.
 */
internal fun syncDirectory(directory: File) {
    runCatching {
        FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }
}
