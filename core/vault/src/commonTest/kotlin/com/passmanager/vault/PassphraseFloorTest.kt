package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.password.PassphraseTooShort
import com.passmanager.format.PmVault
import com.passmanager.format.VaultContents
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * R-VAULT-13: a passphrase is held to the floor where it is chosen — creating a vault,
 * changing its passphrase, writing an export — and never where it is entered (ADR-0012 §3).
 */
class PassphraseFloorTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)
    private val fourteen = "fourteen chars"
    private val fifteen = "fifteen chars!!"

    private fun create(store: InMemoryVaultStore, passphrase: String): VaultSession =
        Secret.ofUtf8(passphrase).use { Vault.create(store, InMemoryBlobs(), it, cheap) }

    /** A vault written the way any earlier version wrote one, under a passphrase it allowed. */
    private fun writtenBeforeTheFloor(passphrase: String): InMemoryVaultStore {
        val store = InMemoryVaultStore()
        store.bytes = Secret.ofUtf8(passphrase).use { PmVault.create(VaultContents(), it, cheap) }
        return store
    }

    private fun unlock(store: InMemoryVaultStore, passphrase: String): UnlockResult =
        Secret.ofUtf8(passphrase).use { Vault.unlock(store, InMemoryBlobs(), it) }

    private fun change(session: VaultSession, current: String, next: String): Boolean =
        Secret.ofUtf8(current).use { a -> Secret.ofUtf8(next).use { b -> session.changePassphrase(a, b, cheap) } }

    @Test
    fun `R-VAULT-13 create throws PassphraseTooShort when the passphrase has 14 code points`() {
        assertFailsWith<PassphraseTooShort> { create(InMemoryVaultStore(), fourteen) }
    }

    @Test
    fun `R-VAULT-13 create writes nothing when the passphrase is too short`() {
        val store = InMemoryVaultStore()
        assertFailsWith<PassphraseTooShort> { create(store, fourteen) }
        assertNull(store.bytes)
    }

    @Test
    fun `R-VAULT-13 create opens the vault when the passphrase has 15 code points`() {
        assertTrue(create(InMemoryVaultStore(), fifteen).items.isEmpty())
    }

    @Test
    fun `R-VAULT-13 changePassphrase throws PassphraseTooShort when the new passphrase has 14 code points`() {
        val session = create(InMemoryVaultStore(), fifteen)
        assertFailsWith<PassphraseTooShort> { change(session, fifteen, fourteen) }
    }

    @Test
    fun `R-VAULT-13 changePassphrase leaves the file unchanged when the new passphrase is too short`() {
        val store = InMemoryVaultStore()
        val session = create(store, fifteen)
        val before = store.bytes?.copyOf()
        assertFailsWith<PassphraseTooShort> { change(session, fifteen, fourteen) }
        assertContentEquals(before, store.bytes)
    }

    @Test
    fun `R-VAULT-13 export throws PassphraseTooShort when the passphrase has 14 code points`() {
        val session = create(InMemoryVaultStore(), fifteen)
        assertFailsWith<PassphraseTooShort> { Secret.ofUtf8(fourteen).use { session.export(it, cheap) } }
    }

    @Test
    fun `R-VAULT-13 unlock opens a vault whose passphrase has 8 characters`() {
        val store = writtenBeforeTheFloor("8 chars!")
        assertIs<UnlockResult.Unlocked>(unlock(store, "8 chars!"))
    }

    @Test
    fun `R-VAULT-13 changePassphrase takes an 8 character passphrase as current when the new one has 15`() {
        val store = writtenBeforeTheFloor("8 chars!")
        val session = assertIs<UnlockResult.Unlocked>(unlock(store, "8 chars!")).session
        assertTrue(change(session, "8 chars!", fifteen))
    }
}
