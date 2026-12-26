package com.passmanager.format.fuzz

import com.passmanager.crypto.Secret
import com.passmanager.domain.item.ItemId
import com.passmanager.format.BlobHeader
import com.passmanager.format.BlobId
import com.passmanager.format.PmBlob
import com.passmanager.format.PmVault
import com.passmanager.format.VaultOpen
import com.passmanager.format.VaultParse
import com.passmanager.testing.Mutator
import com.passmanager.testing.Reseal
import com.passmanager.testing.TestData
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.fail

internal class FormatFuzzTest {

    @Test
    fun `R-VAULT-12 PmVault parse rejects damaged input with a typed result`() {
        val deviceBytes = TestData.fixture("vault/v2-device.pmvault")
        val exportBytes = TestData.fixture("vault/v2-export.pmvault")
        val seeds = listOf(deviceBytes, exportBytes)
        val seed = TestData.FuzzSeed xor 0x11L
        val mutator = Mutator(seed)
        // Descriptor memoryKib (11), first slot bodyLength (33), first record length (96).
        val lengthOffsets = intArrayOf(11, 33, 96)

        repeat(TestData.FuzzIterations) { i ->
            val base = seeds[mutator.random.nextInt(seeds.size)]
            val maxBoundary = if (mutator.random.nextBoolean()) MaxVaultRecordSize else base.size
            val input = mutator.mutate(
                seedInput = base,
                maxLengthBoundary = maxBoundary,
                lengthFieldOffsets = lengthOffsets,
            )
            val parsed = try {
                PmVault.parse(input)
            } catch (t: Throwable) {
                failCrash("PmVault.parse", seed, i, input, t)
            }
            // Never call openWithPassphrase here: a mutated descriptor can ask for 256 MiB x 16 of Argon2.
            when (parsed) {
                is VaultParse.Sealed,
                is VaultParse.Damaged,
                is VaultParse.Unsupported,
                VaultParse.NotAVault,
                -> Unit
            }
        }
    }

    @Test
    fun `R-VAULT-12 PmBlob readHeader rejects damaged input with a typed result`() {
        val seeds = blobSeeds()
        val seed = TestData.FuzzSeed xor 0x12L
        val mutator = Mutator(seed)
        // PrefixSize is 4 + 1 + 16 + 60 = 81; the header record's u32 length starts there.
        val lengthOffsets = intArrayOf(81)

        seeds.use {
            repeat(TestData.FuzzIterations) { i ->
                val (key, base) = seeds[mutator.random.nextInt(seeds.size)]
                val maxBoundary = if (mutator.random.nextBoolean()) PmBlob.MaxHeaderSize else PmBlob.MaxContentSize
                val input = mutator.mutate(
                    seedInput = base,
                    maxLengthBoundary = maxBoundary,
                    lengthFieldOffsets = lengthOffsets,
                )
                try {
                    PmBlob.readHeader(key, input)
                } catch (t: Throwable) {
                    failCrash("PmBlob.readHeader", seed, i, input, t)
                }
            }
        }
    }

    @Test
    fun `R-VAULT-12 PmBlob readContent rejects damaged input with a typed result`() {
        val seeds = blobSeeds()
        val seed = TestData.FuzzSeed xor 0x13L
        val mutator = Mutator(seed)
        val lengthOffsets = intArrayOf(81)

        seeds.use {
            repeat(TestData.FuzzIterations) { i ->
                val (key, base) = seeds[mutator.random.nextInt(seeds.size)]
                val maxBoundary = if (mutator.random.nextBoolean()) PmBlob.MaxContentSize else base.size
                val input = mutator.mutate(
                    seedInput = base,
                    maxLengthBoundary = maxBoundary,
                    lengthFieldOffsets = lengthOffsets,
                )
                val opened = try {
                    PmBlob.readContent(key, input)
                } catch (t: Throwable) {
                    failCrash("PmBlob.readContent", seed, i, input, t)
                }
                opened?.destroy()
            }
        }
    }

    @Test
    fun `R-VAULT-12 PmVault opens a damaged body behind a valid tag with a typed result`() {
        val device = TestData.fixture("vault/v2-device.pmvault")
        val sealed = assertIs<VaultParse.Sealed>(PmVault.parse(device))
        val opened = Secret.ofUtf8(DevicePassphrase).use { assertIs<VaultOpen.Opened>(sealed.openWithPassphrase(it)) }
        val seed = TestData.FuzzSeed xor 0x14L
        val mutator = Mutator(seed)

        opened.vaultKey.use { vaultKey ->
            repeat(TestData.FuzzIterations) { i ->
                var body = ByteArray(0)
                val input = Reseal.vaultBody(device, vaultKey) { plain -> mutator.mutateLengthPrefixedJson(plain).also { body = it.copyOf() } }
                try {
                    assertIs<VaultParse.Sealed>(PmVault.parse(input)).openWithVaultKey(vaultKey)
                } catch (t: Throwable) {
                    failCrash("PmVault body", seed, i, body, t)
                }
            }
        }
    }

    @Test
    fun `R-VAULT-12 PmBlob readHeader takes damaged details behind a valid tag with a typed result`() {
        val seeds = blobSeeds()
        val seed = TestData.FuzzSeed xor 0x15L
        val mutator = Mutator(seed)

        seeds.use {
            repeat(TestData.FuzzIterations) { i ->
                val (key, base) = seeds[mutator.random.nextInt(seeds.size)]
                var header = ByteArray(0)
                val input = Reseal.blobHeader(base, key) { json ->
                    val changed = if (mutator.random.nextBoolean()) mutator.mutateJson(json) else mutator.mutate(json)
                    changed.also { header = it }
                }
                try {
                    PmBlob.readHeader(key, input)
                } catch (t: Throwable) {
                    failCrash("PmBlob header", seed, i, header, t)
                }
            }
        }
    }

    /** Each attachment with the vault key that opens it: the export's own, and one written here. */
    private fun blobSeeds(): List<Pair<Secret, ByteArray>> {
        val export = assertIs<VaultParse.Sealed>(PmVault.parse(TestData.fixture("vault/v2-export.pmvault")))
        val exportKey = Secret.ofUtf8(ExportPassphrase).use { assertIs<VaultOpen.Opened>(export.openWithPassphrase(it)) }.vaultKey

        val vaultKey = Secret.of(ByteArray(32) { (it + 1).toByte() })
        val itemId = requireNotNull(ItemId.parse("00000000-0000-4000-8000-000000000004")) {
            "invalid synthetic itemId"
        }
        val header = BlobHeader(
            itemId = itemId,
            filename = "note.txt",
            mimeType = "text/plain",
            size = 16L,
            createdAt = 1_700_000_011_000L,
        )
        val keyedBlob = Secret.of("0123456789abcdef".encodeToByteArray()).use { content ->
            PmBlob.create(vaultKey, BlobId(ByteArray(PmBlob.IdSize) { 0x42 }), header, content)
        }
        return listOf(exportKey to export.attachments.single().read(), vaultKey to keyedBlob)
    }

    private inline fun List<Pair<Secret, ByteArray>>.use(block: () -> Unit) {
        try {
            block()
        } finally {
            forEach { (key, _) -> key.destroy() }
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
        const val MaxVaultRecordSize = 64 * 1024 * 1024
    }
}
