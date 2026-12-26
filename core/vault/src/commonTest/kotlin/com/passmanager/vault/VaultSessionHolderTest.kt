package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The one open vault, and what a lock means for work that was already under way (ADR-0005 M2). */
class VaultSessionHolderTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)
    private val store = InMemoryVaultStore()
    private val holder = VaultSessionHolder(store, InMemoryBlobs(), MemoryFreshness())

    private fun created(): UnlockResult.Unlocked = Secret.ofUtf8(TestPassphrase).use { holder.create(it, cheap) }
    private fun unlocked(): UnlockResult = Secret.ofUtf8(TestPassphrase).use(holder::unlock)

    @Test
    fun `R-VAULT-17 open leaves the vault locked when it was locked during the derivation`() {
        val ticket = holder.ticket()
        val late = created()

        holder.lock()

        assertFalse(holder.open(late, ticket))
        assertNull(holder.session)
        assertTrue(late.session.isLocked, "the session nobody adopted still holds the key")
    }

    @Test
    fun `R-VAULT-17 open leaves the vault closed when it was deleted during the derivation`() {
        val ticket = holder.ticket()
        val late = created()

        holder.destroy()

        assertFalse(holder.open(late, ticket))
        assertFalse(store.exists())
    }

    @Test
    fun `R-VAULT-17 open adopts the vault when nothing locked it meanwhile`() {
        created().session.lock()
        val ticket = holder.ticket()

        assertTrue(holder.open(assertIs<UnlockResult.Unlocked>(unlocked()), ticket))

        assertFalse(assertNotNull(holder.session).isLocked)
    }

    @Test
    fun `R-VAULT-17 lock tells the features before the key goes`() {
        holder.open(created(), holder.ticket())
        val lockedWhenTold = mutableListOf<Boolean?>()
        holder.onLocked { lockedWhenTold += holder.session?.isLocked }

        holder.lock()

        assertEquals(listOf<Boolean?>(false), lockedWhenTold)
    }

    @Test
    fun `R-FLOW-02 a wrong passphrase opens nothing`() {
        created().session.lock()
        val refused = Secret.ofUtf8(OtherPassphrase).use(holder::unlock)

        assertFalse(holder.open(refused, holder.ticket()))
        assertNull(holder.session)
    }
}
