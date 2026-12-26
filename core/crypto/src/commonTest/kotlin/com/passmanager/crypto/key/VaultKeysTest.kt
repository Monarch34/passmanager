package com.passmanager.crypto.key

import com.passmanager.crypto.Secret
import com.passmanager.crypto.aead.AesGcm
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.crypto.toHex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** Cheap parameters: what is under test is the wrapping, not Argon2. */
class VaultKeysTest {

    private val cheap = Argon2Parameters(memoryKib = 32, iterations = 1, parallelism = 1)

    @Test
    fun `a wrapped key comes back`() {
        val salt = VaultKeys.generateSalt()
        val kek = VaultKeys.deriveKeyEncryptionKey(Secret.ofUtf8("open sesame"), salt, cheap)
        val vaultKey = VaultKeys.generateVaultKey()

        val wrapped = VaultKeys.wrap(kek, vaultKey)
        assertEquals(VaultKeys.WrappedSize, wrapped.size)
        assertEquals(vaultKey.toByteArray().toHex(), VaultKeys.unwrap(kek, wrapped)?.toByteArray()?.toHex())
    }

    @Test
    fun `the wrong passphrase yields nothing`() {
        val salt = VaultKeys.generateSalt()
        val wrapped = VaultKeys.wrap(
            VaultKeys.deriveKeyEncryptionKey(Secret.ofUtf8("right"), salt, cheap),
            VaultKeys.generateVaultKey(),
        )
        val wrong = VaultKeys.deriveKeyEncryptionKey(Secret.ofUtf8("wrong"), salt, cheap)
        assertNull(VaultKeys.unwrap(wrong, wrapped))
    }

    @Test
    fun `the same passphrase under a different salt is a different key`() {
        val passphrase = Secret.ofUtf8("open sesame")
        val first = VaultKeys.deriveKeyEncryptionKey(passphrase, VaultKeys.generateSalt(), cheap)
        val second = VaultKeys.deriveKeyEncryptionKey(passphrase, VaultKeys.generateSalt(), cheap)
        assertNotEquals(first.toByteArray().toHex(), second.toByteArray().toHex())
    }

    @Test
    fun `rewrapping the same key never repeats a nonce`() {
        val vaultKey = VaultKeys.generateVaultKey()
        val salt = VaultKeys.generateSalt()
        val old = VaultKeys.deriveKeyEncryptionKey(Secret.ofUtf8("first"), salt, cheap)
        val new = VaultKeys.deriveKeyEncryptionKey(Secret.ofUtf8("second"), salt, cheap)

        val underOld = VaultKeys.wrap(old, vaultKey)
        val underNew = VaultKeys.wrap(new, vaultKey)
        val againUnderOld = VaultKeys.wrap(old, vaultKey)

        assertNotEquals(underOld.toHex(), againUnderOld.toHex(), "same key wrapped twice")
        assertEquals(vaultKey.toByteArray().toHex(), VaultKeys.unwrap(old, underOld)?.toByteArray()?.toHex())
        assertEquals(vaultKey.toByteArray().toHex(), VaultKeys.unwrap(new, underNew)?.toByteArray()?.toHex())
        assertEquals(vaultKey.toByteArray().toHex(), VaultKeys.unwrap(old, againUnderOld)?.toByteArray()?.toHex())
        assertNull(VaultKeys.unwrap(new, underOld), "the old wrapping under the new key")
    }

    @Test
    fun `one vault key can be wrapped under two independent keys`() {
        val vaultKey = VaultKeys.generateVaultKey()
        val fromPassphrase =
            VaultKeys.deriveKeyEncryptionKey(Secret.ofUtf8("passphrase"), VaultKeys.generateSalt(), cheap)
        val fromKeystore = VaultKeys.generateVaultKey()

        val a = VaultKeys.wrap(fromPassphrase, vaultKey)
        val b = VaultKeys.wrap(fromKeystore, vaultKey)
        assertEquals(vaultKey.toByteArray().toHex(), VaultKeys.unwrap(fromPassphrase, a)?.toByteArray()?.toHex())
        assertEquals(vaultKey.toByteArray().toHex(), VaultKeys.unwrap(fromKeystore, b)?.toByteArray()?.toHex())
        assertNull(VaultKeys.unwrap(fromPassphrase, b), "one path unwrapping the other's blob")
    }

    @Test
    fun `a blob sealed without the wrap context does not unwrap`() {
        val kek = VaultKeys.generateVaultKey()
        val nonce = ByteArray(AesGcm.NonceSize) { 7 }
        val forged = nonce + AesGcm.seal(kek, nonce, VaultKeys.generateVaultKey())
        assertEquals(VaultKeys.WrappedSize, forged.size)
        assertNull(VaultKeys.unwrap(kek, forged))
    }

    @Test
    fun `a blob of the wrong size is rejected rather than decrypted`() {
        val kek = VaultKeys.generateVaultKey()
        val wrapped = VaultKeys.wrap(kek, VaultKeys.generateVaultKey())
        assertNull(VaultKeys.unwrap(kek, wrapped.copyOf(wrapped.size - 1)))
        assertNull(VaultKeys.unwrap(kek, wrapped + 0.toByte()))
        assertNull(VaultKeys.unwrap(kek, ByteArray(0)))
    }
}
