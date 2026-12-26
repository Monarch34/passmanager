package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Threads, so JVM only: the lock is the platform's and the race is between two of them. */
class LockDuringWriteTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    @Test
    fun `R-VAULT-10 lock waits for a save in progress, which completes`() {
        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()
        val session = Secret.ofUtf8(TestPassphrase).use { Vault.create(store, blobs, it, cheap) }
        val reading = CountDownLatch(1)
        val resume = CountDownLatch(1)
        // The save stops after it has read the file and before it seals: the key is about to
        // be used.
        store.afterNextRead = {
            reading.countDown()
            resume.await(TimeoutSeconds, TimeUnit.SECONDS)
        }

        val failure = AtomicReference<Throwable?>()
        val saver = thread { recordFailureIn(failure) { session.save(note("saved while locking")) } }
        assertTrue(reading.await(TimeoutSeconds, TimeUnit.SECONDS))
        val locker = thread { session.lock() }
        waitUntilBlockedOrDone(locker)
        resume.countDown()
        saver.join()
        locker.join()

        assertNull(failure.get())
        assertTrue(session.isLocked)
        val reopened = Secret.ofUtf8(TestPassphrase).use { Vault.unlock(store, blobs, it) }
        val items = (reopened as UnlockResult.Unlocked).session.items
        assertEquals(listOf("saved while locking"), items.map { it.payload.title })
    }

    @Test
    fun `R-IMPORT-08 the vault locks without waiting for the attachments an import is writing`() {
        val phone = Secret.ofUtf8(TestPassphrase).use { Vault.create(InMemoryVaultStore(), InMemoryBlobs(), it, cheap) }
        val item = note("Passport").also(phone::save)
        Secret.of(ByteArray(64)).use { phone.attach(item.id, "scan.png", "image/png", it, createdAt = item.createdAt) }
        val file = Secret.ofUtf8(OtherPassphrase).use { phone.export(it, cheap).file }
        val blobs = InMemoryBlobs()
        val session = Secret.ofUtf8(TestPassphrase).use { Vault.create(InMemoryVaultStore(), blobs, it, cheap) }
        val ready = Secret.ofUtf8(OtherPassphrase).use { session.read(file, it, item.createdAt) } as ImportRead.Ready
        var lockedMeanwhile = false
        blobs.beforeWrite = {
            val locker = thread { session.lock() }
            waitUntilBlockedOrDone(locker)
            lockedMeanwhile = session.isLocked
        }

        ready.apply()

        assertTrue(lockedMeanwhile)
        assertEquals(1, blobs.list().size)
    }

    private fun note(title: String) = VaultItem(
        id = ItemId.random(),
        createdAt = 1_700_000_000_000,
        updatedAt = 1_700_000_000_000,
        payload = ItemPayload.Note(title = title, notes = SecretText.of("")),
    )

    /** Until [thread] is parked on a lock or has finished: either way it has made its move. */
    private fun waitUntilBlockedOrDone(thread: Thread) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TimeoutSeconds)
        while (System.nanoTime() < deadline) {
            when (thread.state) {
                Thread.State.WAITING, Thread.State.TIMED_WAITING, Thread.State.BLOCKED,
                Thread.State.TERMINATED -> return
                else -> Thread.onSpinWait()
            }
        }
        error("the locking thread neither waited nor finished")
    }

    private inline fun recordFailureIn(failure: AtomicReference<Throwable?>, block: () -> Unit) {
        try {
            block()
        } catch (e: IllegalStateException) {
            failure.set(e)
        }
    }

    private companion object {
        const val TimeoutSeconds = 10L
    }
}
