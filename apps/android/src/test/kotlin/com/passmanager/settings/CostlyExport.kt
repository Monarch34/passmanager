package com.passmanager.settings

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.vault.BlobFileStore
import com.passmanager.vault.Vault
import com.passmanager.vault.VaultFileLock
import com.passmanager.vault.VaultFileStore
import com.passmanager.vault.VaultLockAttempt

/** One pass more than this app's exports ask for, so opening it is asked about first (R-IMPORT-03). */
internal val MorePasses =
    Argon2Parameters(memoryKib = 8192, iterations = Argon2Parameters.Export.iterations + 1, parallelism = 1)

/** An export from another vault, sealed under [passphrase] at the cost of [MorePasses]. */
internal fun costlyExport(passphrase: String): ByteArray {
    val session = Secret.ofUtf8("another vault's passphrase").use {
        Vault.create(MemoryStore(), MemoryBlobs(), it, Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1))
    }
    session.save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Bank", notes = SecretText.of("pin 0000"))))
    return Secret.ofUtf8(passphrase).use { session.export(it, MorePasses).file }
}

private class MemoryStore : VaultFileStore {
    private var bytes: ByteArray? = null
    override fun exists() = bytes != null
    override fun read() = bytes ?: error("no vault")
    override fun write(bytes: ByteArray) {
        this.bytes = bytes
    }
    override fun delete() {
        bytes = null
    }
    override fun lock(timeoutMillis: Long): VaultLockAttempt = VaultLockAttempt.Acquired(
        object : VaultFileLock {
            override fun release() = Unit
        },
    )
}

private class MemoryBlobs : BlobFileStore {
    private val files = LinkedHashMap<String, ByteArray>()
    override fun list() = files.keys.toList()
    override fun read(id: String) = files[id] ?: error("no such attachment")
    override fun readPrefix(id: String, maxBytes: Int) = read(id).let { it.copyOf(minOf(maxBytes, it.size)) }
    override fun write(id: String, bytes: ByteArray) {
        files[id] = bytes
    }
    override fun delete(id: String) {
        files.remove(id)
    }
    override fun sweepUnfinished() = Unit
}
