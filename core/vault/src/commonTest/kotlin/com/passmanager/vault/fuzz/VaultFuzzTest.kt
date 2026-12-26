package com.passmanager.vault.fuzz

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.format.PmVault
import com.passmanager.format.VaultDescriptor
import com.passmanager.format.VaultOpen
import com.passmanager.format.VaultParse
import com.passmanager.testing.Mutator
import com.passmanager.testing.Reseal
import com.passmanager.testing.TestData
import com.passmanager.vault.ImportRead
import com.passmanager.vault.InMemoryBlobs
import com.passmanager.vault.InMemoryVaultStore
import com.passmanager.vault.UnlockResult
import com.passmanager.vault.Vault
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

internal class VaultFuzzTest {

    private val minimumArgon2 = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    @Test
    fun `R-VAULT-12 VaultSession read rejects damaged input with a typed result`() {
        val exportBytes = TestData.fixture("vault/v2-export.pmvault")
        val deviceBytes = TestData.fixture("vault/v2-device.pmvault")
        val seeds = listOf(exportBytes, deviceBytes)
        val seed = TestData.FuzzSeed xor 0x21L
        val mutator = Mutator(seed)
        val lengthOffsets = intArrayOf(11, 33, 96)

        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()
        val session = Secret.ofUtf8("receiver-passphrase").use {
            Vault.create(store, blobs, it, minimumArgon2)
        }
        try {
            Secret.ofUtf8(ExportPassphrase).use { passphrase ->
                repeat(TestData.FuzzIterations) { i ->
                    val base = seeds[mutator.random.nextInt(seeds.size)]
                    val input = mutator.mutate(
                        seedInput = base,
                        maxLengthBoundary = base.size,
                        lengthFieldOffsets = lengthOffsets,
                    )
                    // Pure parse stage only: skip inputs that still parse as Sealed so a mutated
                    // descriptor never triggers Argon2 derivation.
                    val parsed = try {
                        PmVault.parse(input)
                    } catch (t: Throwable) {
                        failCrash("VaultSession.read(parse)", seed, i, input, t)
                    }
                    if (parsed is VaultParse.Sealed) return@repeat

                    val read = try {
                        session.read(input, passphrase, now = ImportNow)
                    } catch (t: Throwable) {
                        failCrash("VaultSession.read", seed, i, input, t)
                    }
                    if (read is ImportRead.Ready) read.discard()
                }
            }
        } finally {
            session.lock()
        }
    }

    @Test
    fun `R-VAULT-12 VaultSession read post-descriptor rejects damaged input with a typed result`() {
        val exportBytes = TestData.fixture("vault/v2-export.pmvault")
        val seed = TestData.FuzzSeed xor 0x22L
        val mutator = Mutator(seed)
        val count = minOf(PostDescriptorImportCases, TestData.FuzzIterations)

        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()
        val session = Secret.ofUtf8("receiver-passphrase").use {
            Vault.create(store, blobs, it, minimumArgon2)
        }
        try {
            Secret.ofUtf8(ExportPassphrase).use { passphrase ->
                repeat(count) { i ->
                    // Mutate only bytes after the 31-byte descriptor so the fixture's minimum
                    // Argon2 parameters stay intact.
                    val input = mutator.mutateAfter(
                        seedInput = exportBytes,
                        preservePrefix = VaultDescriptor.Size,
                        maxLengthBoundary = exportBytes.size,
                    )
                    val read = try {
                        session.read(input, passphrase, now = ImportNow)
                    } catch (t: Throwable) {
                        failCrash("VaultSession.read(post-descriptor)", seed, i, input, t)
                    }
                    if (read is ImportRead.Ready) read.discard()
                }
            }
        } finally {
            session.lock()
        }
    }

    @Test
    fun `R-VAULT-12 VaultSession read takes a damaged export body behind a valid tag with a typed result`() {
        val export = TestData.fixture("vault/v2-export.pmvault")
        val sealed = assertIs<VaultParse.Sealed>(PmVault.parse(export))
        val exportKey = Secret.ofUtf8(ExportPassphrase).use {
            assertIs<VaultOpen.Opened>(sealed.openWithPassphrase(it))
        }.vaultKey
        val seed = TestData.FuzzSeed xor 0x24L
        val mutator = Mutator(seed)
        // Each read derives the export's key from its passphrase; the fixture's Argon2 is minimal.
        val count = minOf(DamagedBodyImportCases, TestData.FuzzIterations)
        var previewed = 0

        val session = Secret.ofUtf8("receiver-passphrase").use {
            Vault.create(InMemoryVaultStore(), InMemoryBlobs(), it, minimumArgon2)
        }
        try {
            exportKey.use { key ->
                Secret.ofUtf8(ExportPassphrase).use { passphrase ->
                    repeat(count) { i ->
                        var body = ByteArray(0)
                        val input = Reseal.vaultBody(export, key) { plain ->
                            mutator.mutateLengthPrefixedJson(plain).also { body = it.copyOf() }
                        }
                        try {
                            val read = session.read(input, passphrase, now = ImportNow)
                            if (read is ImportRead.Ready) {
                                previewed++
                                if (mutator.random.nextBoolean()) read.apply() else read.discard()
                            }
                        } catch (t: Throwable) {
                            failCrash("VaultSession.read(body)", seed, i, body, t)
                        }
                    }
                }
            }
        } finally {
            session.lock()
        }
        assertTrue(previewed > 0, "no damaged body ever reached the import preview (seed=$seed)")
    }

    @Test
    fun `R-VAULT-12 Vault unlock post-descriptor rejects damaged input with a typed result`() {
        val deviceBytes = TestData.fixture("vault/v2-device.pmvault")
        val seed = TestData.FuzzSeed xor 0x23L
        val mutator = Mutator(seed)
        val count = minOf(PostDescriptorUnlockCases, TestData.FuzzIterations)

        Secret.ofUtf8(DevicePassphrase).use { passphrase ->
            repeat(count) { i ->
                val input = mutator.mutateAfter(
                    seedInput = deviceBytes,
                    preservePrefix = VaultDescriptor.Size,
                    maxLengthBoundary = deviceBytes.size,
                )
                val store = InMemoryVaultStore().apply { bytes = input }
                val blobs = InMemoryBlobs()
                val result = try {
                    Vault.unlock(store, blobs, passphrase)
                } catch (t: Throwable) {
                    failCrash("Vault.unlock(post-descriptor)", seed, i, input, t)
                }
                if (result is UnlockResult.Unlocked) result.session.lock()
            }
        }
    }

    private fun failCrash(target: String, seed: Long, iteration: Int, input: ByteArray, error: Throwable): Nothing {
        fail(
            "$target threw ${error::class.simpleName}: ${error.message} " +
                "(seed=$seed iter=$iteration len=${input.size} hex=${Mutator.formatHex(input)})",
            error,
        )
    }

    private companion object {
        const val DevicePassphrase = "fixture-passphrase-1"
        const val ExportPassphrase = "fixture-passphrase-2"
        const val ImportNow = 1_800_000_000_000L
        const val PostDescriptorImportCases = 30
        const val PostDescriptorUnlockCases = 20
        const val DamagedBodyImportCases = 200
    }
}
