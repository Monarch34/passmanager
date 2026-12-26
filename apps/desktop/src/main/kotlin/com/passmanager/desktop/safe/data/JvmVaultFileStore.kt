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
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.SecureRandom

/**
 * The new vault is written whole to a temporary file, forced to the disk, then renamed over the old one: after a crash
 * there is the old vault or the new one, never half of one.
 */
class JvmVaultFileStore(directory: File, private val name: String = VaultName) : VaultFileStore {

    private val directory: File = directory.absoluteFile
    private val file = File(this.directory, name)
    private val lockFile = File(this.directory, LockName)

    override fun exists(): Boolean = file.isFile

    // Not File.readBytes: on Windows that keeps the file from being replaced meanwhile.
    override fun read(): ByteArray = Files.readAllBytes(file.toPath())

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

    /** The OS drops the lock if the process dies. A holder in this same process counts as held, not as an error. */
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
            // Nothing is held, so nothing stays open.
            channel.close()
            throw e
        }
    }

    /** Only the lock's holder may call this: another writer's temporary file may still be in use. */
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

    /** Random, so that no other writer can replace it. */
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

/** The safe's file and its second copy. */
fun vaultFiles(directory: File) =
    VaultKeptTwice(JvmVaultFileStore(directory), JvmVaultFileStore(directory, "$VaultName.copy"))

/** The copy's name starts with this and a dot, so whoever holds the lock also sweeps what a dead writer of the copy left. */
private const val VaultName = "vault.pmvault"

internal fun writeAtomically(temporary: File, destination: File, bytes: ByteArray) =
    writeAtomically(temporary, destination) { it.write(bytes) }

/** Forces [temporary] to the disk before the rename, so that a crash leaves the old file or the new one. */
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
        channel.force(true)
    }
    try {
        moveOnceFree(temporary, destination)
    } catch (_: AtomicMoveNotSupportedException) {
        // No atomic rename on this filesystem; the save should still happen.
        Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

/** Windows refuses while another program, a virus scanner for one, has [destination] open: usually for a moment. */
private fun moveOnceFree(temporary: File, destination: File) {
    val deadline = System.nanoTime() + MoveTimeoutNanos
    while (true) {
        try {
            Files.move(
                temporary.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            return
        } catch (e: AccessDeniedException) {
            if (System.nanoTime() >= deadline) throw e
            Thread.sleep(MoveRetryMillis)
        }
    }
}

private const val MoveTimeoutNanos = 2_000_000_000L
private const val MoveRetryMillis = 5L

/** Makes a rename survive a power failure. Windows cannot open a directory, so a failure is ignored. */
internal fun syncDirectory(directory: File) {
    runCatching {
        FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }
}
