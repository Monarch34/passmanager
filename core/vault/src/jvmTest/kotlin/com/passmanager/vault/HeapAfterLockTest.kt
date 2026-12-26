package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.sun.management.HotSpotDiagnosticMXBean
import java.lang.management.ManagementFactory
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.SecureRandom
import kotlin.io.path.deleteIfExists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Searches the whole JVM heap, unreachable objects included, for the vault's secrets in every
 * encoding a `String` or a `CharArray` would leave (ADR-0013).
 *
 * The secrets are random and the test keeps them only masked until the dump is taken, so that it
 * does not find its own copy.
 */
class HeapAfterLockTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)
    private val random = SecureRandom()
    private val masks = ArrayList<Pair<ByteArray, ByteArray>>()

    /** Owned by the field; the test remembers it only masked. */
    private fun secret(): SecretText {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val bytes = ByteArray(SecretLength) { alphabet[random.nextInt(alphabet.length)].code.toByte() }
        val mask = ByteArray(SecretLength).also(random::nextBytes)
        masks += mask to ByteArray(SecretLength) { (bytes[it].toInt() xor mask[it].toInt()).toByte() }
        return SecretText.adopt(Secret.adopt(bytes))
    }

    private fun item(payload: ItemPayload) = VaultItem(ItemId.random(), 1_700_000_000_000, 1_700_000_000_000, payload)

    @Test
    fun `R-CRYPTO-05 after a lock the heap holds no secret as text`() {
        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()

        // Every kind of secret field goes through the body writer.
        val first = Secret.ofUtf8(TestPassphrase).use { Vault.create(store, blobs, it, cheap) }
        first.save(item(ItemPayload.Login("Mail", notes = secret(), username = "ayse", password = secret())))
        first.save(item(ItemPayload.Card("Card", notes = secret(), cardNumber = secret(), cardCvc = secret())))
        first.save(
            item(
                ItemPayload.Bank(
                    "Bank", notes = secret(), accountNumber = secret(), password = secret(),
                    previousPasswords = listOf(secret(), secret()),
                ),
            ),
        )
        first.lock()

        // Read, searched through every secret, changed, put under another passphrase, locked.
        val second = Secret.ofUtf8(TestPassphrase).use {
            assertIs<UnlockResult.Unlocked>(Vault.unlock(store, blobs, it)).session
        }
        assertEquals(3, second.items.size)
        assertEquals(emptyList(), second.search("nothing has this"))
        val note = item(ItemPayload.Note("Note", notes = secret()))
        second.save(note)
        second.save(note.copy(payload = ItemPayload.Note("Note", notes = secret())))
        second.delete(note.id, now = 1_700_000_000_001)
        Secret.ofUtf8(TestPassphrase).use { current ->
            Secret.ofUtf8(OtherPassphrase).use { next -> assertTrue(second.changePassphrase(current, next, cheap)) }
        }
        second.lock()

        val found = dumpAndSearch()
        assertEquals(emptyList(), found, "secrets found in the heap after the lock")
    }

    /** Names each secret found and the encoding it was found in. */
    private fun dumpAndSearch(): List<String> {
        val dir = Files.createTempDirectory("heap-after-lock")
        val file = dir.resolve("heap.hprof")
        try {
            ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean::class.java)
                .dumpHeap(file.toString(), /* live = */ false)
            // Only now does any secret exist unmasked on the test's side.
            val patterns = masks.flatMapIndexed { index, (mask, masked) ->
                val plain = ByteArray(SecretLength) { (masked[it].toInt() xor mask[it].toInt()).toByte() }
                listOf(
                    "secret $index as UTF-8" to plain,
                    "secret $index as UTF-16LE" to wide(plain, littleEndian = true),
                    "secret $index as UTF-16BE" to wide(plain, littleEndian = false),
                )
            }
            return search(file, patterns)
        } finally {
            file.deleteIfExists()
            dir.deleteIfExists()
        }
    }

    private fun wide(ascii: ByteArray, littleEndian: Boolean) = ByteArray(ascii.size * 2) {
        if ((it % 2 == 0) == littleEndian) ascii[it / 2] else 0
    }

    private fun search(file: Path, patterns: List<Pair<String, ByteArray>>): List<String> {
        val found = LinkedHashSet<String>()
        FileChannel.open(file, StandardOpenOption.READ).use { channel ->
            val size = channel.size()
            val overlap = patterns.maxOf { it.second.size }
            var start = 0L
            while (start < size) {
                val length = minOf(Chunk.toLong() + overlap, size - start).toInt()
                val buffer = channel.map(FileChannel.MapMode.READ_ONLY, start, length.toLong())
                val bytes = ByteArray(length).also { buffer.get(it) }
                for ((name, pattern) in patterns) if (name !in found && indexOf(bytes, pattern) >= 0) found += name
                start += Chunk
            }
        }
        return found.toList()
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        val first = needle[0]
        outer@ for (i in 0..haystack.size - needle.size) {
            if (haystack[i] != first) continue
            for (k in 1 until needle.size) if (haystack[i + k] != needle[k]) continue@outer
            return i
        }
        return -1
    }

    private companion object {
        const val SecretLength = 24
        const val Chunk = 64 shl 20
    }
}
