package com.passmanager.vault

import com.passmanager.format.VaultSource

/** Long enough for [PassphrasePolicy] (ADR-0012): the one line to change if the floor moves. */
internal const val TestPassphrase = "correct horse battery staple"

internal const val OtherPassphrase = "an export passphrase, not the vault's"

internal class InMemoryVaultStore : VaultFileStore {
    var bytes: ByteArray? = null
    var writes = 0

    /** A full disk: a write throws, and leaves what was there. */
    var full = false

    var beforeWrite: () -> Unit = {}

    /** A file that will not go. Says nothing, like `File.delete`. */
    var stuck = false

    /** For single-threaded tests only: a second ask times out at once. */
    var held = false
        private set

    /** Runs once, after the next read has taken its bytes: another session's write in between. */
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

    /** In bytes, of a single read. */
    var largestRead = 0

    /** Whose details were read, in order. */
    val prefixesRead = mutableListOf<String>()

    /** What interrupted writes left: on the disk, and in no listing. */
    val unfinished = mutableSetOf<String>()

    var unreadable: String? = null

    /** Runs before each whole read. */
    var beforeRead: () -> Unit = {}

    var beforeWrite: () -> Unit = {}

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
        check(id != unreadable) { "read error" }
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

internal class FileInMemory(private val file: ByteArray) : VaultSource {
    var largestRead = 0

    var beforeRead: (count: Int) -> Unit = {}
    override val size get() = file.size
    override fun read(offset: Int, count: Int): ByteArray {
        beforeRead(count)
        largestRead = maxOf(largestRead, count)
        return file.copyOfRange(offset, offset + count)
    }
}
