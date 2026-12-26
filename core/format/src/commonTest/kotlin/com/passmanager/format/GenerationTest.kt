package com.passmanager.format

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.crypto.key.VaultKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The body's `generation` member and schema 2 (ADR-0014 §1). */
class GenerationTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    private fun open(bytes: ByteArray, passphrase: String = "open sesame"): VaultContents =
        assertIs<VaultOpen.Opened>(
            assertIs<VaultParse.Sealed>(PmVault.parse(bytes)).openWithPassphrase(Secret.ofUtf8(passphrase)),
        ).contents

    @Test
    fun `R-VAULT-15 the generation is sealed in the body and read back`() {
        val bytes = PmVault.create(VaultContents().withGeneration(7), Secret.ofUtf8("open sesame"), cheap)
        assertEquals(7, open(bytes).generation)
    }

    @Test
    fun `R-VAULT-11 a body without a generation reads as generation 0`() {
        val bytes = PmVault.create(VaultContents(), Secret.ofUtf8("open sesame"), cheap)
        assertEquals(0, open(bytes).generation)
        val decoded = VaultBodyCodec.decode("""{"items":[]}""")
        assertEquals(0, decoded.body.generation)
    }

    @Test
    fun `R-VAULT-11 a file written here says schema 2 and still admits a schema-1 reader`() {
        val bytes = PmVault.create(VaultContents(), Secret.ofUtf8("open sesame"), cheap)
        val descriptor = assertIs<VaultParse.Sealed>(PmVault.parse(bytes)).descriptor
        assertEquals(2, descriptor.schema)
        assertEquals(1, descriptor.minSchema)
    }

    @Test
    fun `R-VAULT-11 re-writing a schema-1 file declares schema 2 and keeps its minSchema`() {
        val oldDescriptor = VaultDescriptor(
            container = VaultDescriptor.Container,
            schema = 1,
            minSchema = 1,
            kdf = cheap,
            salt = VaultKeys.generateSalt(),
        )
        VaultKeys.generateVaultKey().use { key ->
            val wrapped = VaultKeys.deriveKeyEncryptionKey(Secret.ofUtf8("p"), oldDescriptor.salt, cheap)
                .use { VaultKeys.wrap(it, key) }
            val bytes = PmVault.write(oldDescriptor, listOf(WrapSlot.passphrase(wrapped)), VaultContents(), key)
            val sealed = assertIs<VaultParse.Sealed>(PmVault.parse(bytes))
            assertEquals(2, sealed.descriptor.schema)
            assertEquals(1, sealed.descriptor.minSchema)
            // The schema is the body's associated data: the body opens under what was written.
            assertNotNull(sealed.openWithVaultKey(key))
        }
    }

    @Test
    fun `R-VAULT-11 a newer writer's member survives beside the generation`() {
        val decoded = VaultBodyCodec.decode("""{"items":[],"generation":5,"future":{"x":1}}""")
        assertEquals(5, decoded.body.generation)
        assertEquals(setOf("future"), decoded.preserved.keys)
        val encoded = VaultBodyCodec.encode(decoded.body, decoded.preserved)
        assertTrue(encoded.contains("\"generation\":5"), encoded)
        assertTrue(encoded.contains("\"future\":{\"x\":1}"), encoded)
    }
}
