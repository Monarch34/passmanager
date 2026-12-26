package com.passmanager.vault

import com.passmanager.format.VaultSource

/**
 * Stores that keep everything in memory, so the session's behaviour can be tested on every
 * target without a filesystem — and so a test can look at exactly what was written.
 */
/** A vault passphrase the core accepts (ADR-0012): the one line to change if the floor moves. */
internal const val TestPassphrase = "correct horse battery staple"

/** A second chosen passphrase: an export's, or the one a change moves to. */
internal const val OtherPassphrase = "an export passphrase, not the vault's"

internal class InMemoryVaultStore : VaultFileStore {
    var bytes: ByteArray? = null
    var writes = 0

    /** A full disk: a write throws, and leaves what was there. */
    var full = false

    /** Runs before a write, while what was there still is. */
    var beforeWrite: () -> Unit = {}

    /** A file that will not go. Says nothing, like `File.delete`. */
    var stuck = false

    /** True while someone holds the lock. Single-threaded tests only; a second ask times out. */
    var held = false
        private set

    /**
     * Runs once, after the next read has taken its bytes: another session's write landing
     * between this session's read and its write.
     */
    var afterNextRead: (() -> Unit)? = null

    override fun exists() = bytes != null
    override fun read(): ByteArray {
        val read = bytes ?: error("no vault")
        afterNextRead?.let {
            afterNextRead = null
            it()
        }
        return read
    }
    override fun write(bytes: ByteArray) {
        beforeWrite()
        check(!full) { "no space left" }
        this.bytes = bytes
        writes++
    }
    override fun delete() {
        if (!stuck) bytes = null
    }
    override fun lock(timeoutMillis: Long): VaultLockAttempt {
        if (held) return VaultLockAttempt.TimedOut
        held = true
        return VaultLockAttempt.Acquired(
            object : VaultFileLock {
                override fun release() {
                    held = false
                }
            },
        )
    }
}

internal class InMemoryBlobs : BlobFileStore {
    val files = LinkedHashMap<String, ByteArray>()

    /** The largest single read, so a test can prove a listing did not read whole files. */
    var largestRead = 0

    /** Whose details were read, in order. */
    val prefixesRead = mutableListOf<String>()

    /** What interrupted writes left: on the disk, and in no listing. */
    val unfinished = mutableSetOf<String>()

    /** An attachment whose bytes the disk will not give back. */
    var unreadable: String? = null

    /** Run before each whole read; the test's way to act in the middle of a longer job. */
    var beforeRead: () -> Unit = {}

    /** Run before each write, for what happens while an import moves its attachments in. */
    var beforeWrite: () -> Unit = {}

    /** How many more writes the disk has room for. */
    var writesLeft = Int.MAX_VALUE

    override fun list() = files.keys.toList()

    override fun read(id: String): ByteArray {
        beforeRead()
        check(id != unreadable) { "read error" }
        val bytes = files[id] ?: error("no such attachment")
        largestRead = maxOf(largestRead, bytes.size)
        return bytes
    }

    override fun readPrefix(id: String, maxBytes: Int): ByteArray {
        val bytes = files[id] ?: error("no such attachment")
        prefixesRead += id
        val taken = bytes.copyOf(minOf(maxBytes, bytes.size))
        largestRead = maxOf(largestRead, taken.size)
        return taken
    }

    override fun write(id: String, bytes: ByteArray) {
        beforeWrite()
        check(writesLeft-- > 0) { "no space left" }
        files[id] = bytes
    }

    override fun delete(id: String) {
        files.remove(id)
    }

    override fun sweepUnfinished() = unfinished.clear()
}

/** What a device remembers about the vaults it opened. */
internal class MemoryFreshness : FreshnessRecord {
    val remembered = HashMap<String, Long>()
    var writes = 0
    override fun highest(vaultId: String): Long? = remembered[vaultId]
    override fun record(vaultId: String, generation: Long) {
        remembered[vaultId] = generation
        writes++
    }
    val only: Long? get() = remembered.values.singleOrNull()
}

/** A backup read a piece at a time, as from a disk. */
internal class FileInMemory(private val file: ByteArray) : VaultSource {
    /** The largest single read, so a test can prove the file was not read whole. */
    var largestRead = 0

    /** Run before each read; the test's way to act in the middle of a restore. */
    var beforeRead: (count: Int) -> Unit = {}
    override val size get() = file.size
    override fun read(offset: Int, count: Int): ByteArray {
        beforeRead(count)
        largestRead = maxOf(largestRead, count)
        return file.copyOfRange(offset, offset + count)
    }
}
