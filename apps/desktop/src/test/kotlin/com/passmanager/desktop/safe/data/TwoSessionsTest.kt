package com.passmanager.desktop.safe.data

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.desktop.tools.Fixtures
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.vault.UnlockResult
import com.passmanager.vault.Vault
import com.passmanager.vault.VaultSession
import java.io.File
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

/** Two sessions on one data directory, as two windows would have, each saving from its own thread. */
class TwoSessionsTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    private fun open(dir: File): VaultSession {
        val result = Secret.ofUtf8(Passphrase).use { Vault.unlock(JvmVaultFileStore(dir), JvmBlobFileStore(dir), it) }
        return (result as UnlockResult.Unlocked).session
    }

    @Test
    fun `R-VAULT-06 every item reaches the file when two sessions save from two threads`() {
        val dir = Files.createTempDirectory("passmanager-sessions").toFile()
        Secret.ofUtf8(Passphrase).use { Vault.create(JvmVaultFileStore(dir), JvmBlobFileStore(dir), it, cheap) }.lock()
        val sessions = listOf(open(dir), open(dir))

        val failures = Collections.synchronizedList(mutableListOf<String>())
        val start = CountDownLatch(1)
        val savers = sessions.mapIndexed { index, session ->
            thread {
                start.await()
                repeat(Rounds) { round ->
                    try {
                        session.save(note("session $index item $round"))
                    } catch (e: IllegalStateException) {
                        failures += "save failed: $e"
                    }
                }
            }
        }
        start.countDown()
        savers.forEach { it.join() }

        assertEquals(emptyList(), failures.take(3), "${failures.size} failures")
        assertEquals(2 * Rounds, open(dir).items.size)
    }

    private fun note(title: String) = VaultItem(
        id = ItemId.random(),
        createdAt = 1_700_000_000_000,
        updatedAt = 1_700_000_000_000,
        payload = ItemPayload.Note(title = title, notes = SecretText.of("")),
    )

    private companion object {
        const val Passphrase = Fixtures.Passphrase
        const val Rounds = 200
    }
}
