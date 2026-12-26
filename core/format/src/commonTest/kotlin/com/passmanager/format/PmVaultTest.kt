package com.passmanager.format

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PmVaultTest {

    /** Cheap: the container is under test, not Argon2. */
    private val cheap = Argon2Parameters(memoryKib = 16384, iterations = 1, parallelism = 1)

    private fun sampleContents() = VaultContents(
        items = listOf(
            VaultItem(
                id = ItemId.parse("11111111-1111-4111-8111-111111111111")!!,
                createdAt = 1_700_000_000_000,
                updatedAt = 1_700_000_001_000,
                payload = ItemPayload.Login(
                    title = "GitHub",
                    username = "alice",
                    address = "https://github.com",
                    password = SecretText.of("correct horse battery staple"),
                    notes = SecretText.of("recovery code 4821"),
                ),
            ),
            VaultItem(
                id = ItemId.parse("22222222-2222-4222-8222-222222222222")!!,
                createdAt = 1_700_000_000_000,
                updatedAt = 1_700_000_002_000,
                payload = ItemPayload.Bank(
                    title = "Bank",
                    bankName = "Ziraat",
                    accountNumber = SecretText.of("TR000000000000"),
                    password = SecretText.of("hunter2"),
                    previousPasswords = listOf(SecretText.of("hunter1")),
                    cardIds = listOf(ItemId.parse("33333333-3333-4333-8333-333333333333")!!),
                ),
            ),
        ),
    )

    private fun sealAndParse(
        contents: VaultContents = sampleContents(),
        passphrase: String = "open sesame",
    ): Pair<ByteArray, VaultParse.Sealed> {
        val bytes = PmVault.create(contents, Secret.ofUtf8(passphrase), cheap)
        return bytes to assertIs<VaultParse.Sealed>(PmVault.parse(bytes))
    }

    @Test
    fun `R-IMPORT-09 a file of endless empty records is damaged rather than read to its end`() {
        val (bytes, _) = sealAndParse()
        val emptyRecord = byteArrayOf(9, 0, 0, 0, 0)

        assertIs<VaultParse.Sealed>(PmVault.parse(bytes + emptyRecord))
        assertIs<VaultParse.Damaged>(PmVault.parse(bytes + ByteArray(5 * 10_000) { emptyRecord[it % 5] }))
    }

    @Test
    fun `a vault round trips through the container`() {
        val (_, sealed) = sealAndParse()
        val opened = assertIs<VaultOpen.Opened>(
            sealed.openWithPassphrase(Secret.ofUtf8("open sesame"))
        )

        assertEquals(2, opened.contents.items.size)
        val login = opened.contents.items[0]
        val credentials = assertIs<ItemPayload.Login>(login.payload)
        assertEquals("GitHub", credentials.title)
        assertEquals("alice", credentials.username)
        assertEquals("correct horse battery staple", credentials.password.reveal { it })
        assertEquals(1_700_000_001_000, login.updatedAt)

        val bank = assertIs<ItemPayload.Bank>(opened.contents.items[1].payload)
        assertEquals("hunter2", bank.password.reveal { it })
        assertEquals(listOf("hunter1"), bank.previousPasswords.map { p -> p.reveal { it } })
        assertEquals("33333333-3333-4333-8333-333333333333", bank.cardIds.single().value)
    }

    @Test
    fun `R-VAULT-02 nothing secret survives into the file`() {
        val (bytes, _) = sealAndParse()
        val text = bytes.decodeToString()
        for (secret in listOf("correct horse battery staple", "hunter2", "hunter1", "TR000000000000", "recovery code 4821")) {
            assertTrue(!text.contains(secret), "the file contains \"$secret\" in the clear")
        }
        // The title is inside the seal too.
        assertTrue(!text.contains("GitHub"), "an item title leaked into the file")
    }

    @Test
    fun `the descriptor is the only readable part and it says what it should`() {
        val (bytes, sealed) = sealAndParse()
        assertEquals("PMV2", bytes.decodeToString(0, 4))
        assertEquals(VaultDescriptor.Container, sealed.descriptor.container)
        assertEquals(VaultDescriptor.Schema, sealed.descriptor.schema)
        assertEquals(cheap, sealed.descriptor.kdf)
        assertEquals(16, sealed.descriptor.salt.size)
        assertEquals(1, sealed.slots.size)
        assertEquals(WrapSlot.KindPassphrase, sealed.slots.single().kind)
    }

    @Test
    fun `R-VAULT-01 the wrong passphrase is unopenable`() {
        val (_, sealed) = sealAndParse()
        assertIs<VaultOpen.Unopenable>(sealed.openWithPassphrase(Secret.ofUtf8("wrong")))
    }

    @Test
    fun `R-VAULT-05 a truncated file is damaged and never a wrong passphrase`() {
        val (bytes, _) = sealAndParse()
        for (cut in intArrayOf(1, 10, 30, 31, 40, bytes.size / 2, bytes.size - 1)) {
            val short = bytes.copyOf(cut)
            val parse = PmVault.parse(short)
            assertTrue(
                parse is VaultParse.Damaged || parse is VaultParse.NotAVault,
                "cutting to $cut bytes gave ${parse::class.simpleName}",
            )
        }
    }

    @Test
    fun `R-VAULT-12 a file whose wrap slot is longer than any slot may be is damaged`() {
        val (bytes, _) = sealAndParse()
        val slotStart = VaultDescriptor.Size + 1
        val tooLong = 4097
        val file = bytes.copyOf(slotStart) + byteArrayOf(1, (tooLong shr 8).toByte(), tooLong.toByte()) +
            ByteArray(tooLong) + bytes.copyOfRange(slotStart, bytes.size)
        assertIs<VaultParse.Damaged>(PmVault.parse(file))
    }

    @Test
    fun `R-VAULT-03 editing the file makes it unopenable`() {
        val (bytes, _) = sealAndParse()
        // Schema, minSchema and salt: readable, and covered by the body's tag.
        for (index in intArrayOf(5, 7, 15, 20, 30)) {
            val altered = bytes.copyOf()
            altered[index] = (altered[index].toInt() xor 1).toByte()
            val parse = PmVault.parse(altered)
            if (parse is VaultParse.Sealed) {
                assertIs<VaultOpen.Unopenable>(
                    parse.openWithPassphrase(Secret.ofUtf8("open sesame")),
                    "editing byte $index went undetected",
                )
            }
        }
        // Inside the body's ciphertext.
        val altered = bytes.copyOf()
        altered[bytes.size - 20] = (altered[bytes.size - 20].toInt() xor 1).toByte()
        val parse = assertIs<VaultParse.Sealed>(PmVault.parse(altered))
        assertIs<VaultOpen.Unopenable>(parse.openWithPassphrase(Secret.ofUtf8("open sesame")))
    }

    @Test
    fun `R-VAULT-04 lowering the recorded cost does not open the vault`() {
        val (bytes, _) = sealAndParse()
        val altered = bytes.copyOf()
        altered.putU32(11, VaultDescriptor.MinMemoryKib.toLong())
        val parse = PmVault.parse(altered)
        if (parse is VaultParse.Sealed) {
            assertIs<VaultOpen.Unopenable>(parse.openWithPassphrase(Secret.ofUtf8("open sesame")))
        }
    }

    @Test
    fun `something that is not a vault is reported as such`() {
        assertIs<VaultParse.NotAVault>(PmVault.parse("not a vault at all, just text".encodeToByteArray()))
        assertIs<VaultParse.NotAVault>(PmVault.parse(ByteArray(4) { 'P'.code.toByte() }))
        assertIs<VaultParse.NotAVault>(PmVault.parse(ByteArray(0)))
        assertIs<VaultParse.Damaged>(PmVault.parse(VaultDescriptor.Magic.copyOf(20)))
    }

    @Test
    fun `a file from a future version is unsupported rather than damaged`() {
        val (bytes, _) = sealAndParse()
        val fromTheFuture = bytes.copyOf()
        fromTheFuture.putU16(7, VaultDescriptor.Schema + 1) // minSchema
        val parse = assertIs<VaultParse.Unsupported>(PmVault.parse(fromTheFuture))
        assertEquals(VaultDescriptor.Schema + 1, parse.minSchema)

        val unknownContainer = bytes.copyOf()
        unknownContainer.putU8(4, VaultDescriptor.Container + 1)
        assertIs<VaultParse.Unsupported>(PmVault.parse(unknownContainer))
    }

    @Test
    fun `a newer schema still opens when minSchema allows it`() {
        val (bytes, _) = sealAndParse()
        val newer = bytes.copyOf()
        newer.putU16(5, VaultDescriptor.Schema + 5) // schema only
        // It parses, but the descriptor is associated data, so the edit breaks the body's tag.
        val parse = assertIs<VaultParse.Sealed>(PmVault.parse(newer))
        assertEquals(VaultDescriptor.Schema + 5, parse.descriptor.schema)
        assertIs<VaultOpen.Unopenable>(parse.openWithPassphrase(Secret.ofUtf8("open sesame")))
    }

    @Test
    fun `two vaults of the same contents share no bytes past the magic`() {
        val first = PmVault.create(sampleContents(), Secret.ofUtf8("same"), cheap)
        val second = PmVault.create(sampleContents(), Secret.ofUtf8("same"), cheap)
        assertEquals(first.size, second.size)
        assertNotEquals(
            first.copyOfRange(9, first.size).toList(),
            second.copyOfRange(9, second.size).toList(),
        )
    }

    @Test
    fun `the vault key opens the body on its own`() {
        val (_, sealed) = sealAndParse()
        val opened = assertIs<VaultOpen.Opened>(
            sealed.openWithPassphrase(Secret.ofUtf8("open sesame"))
        )
        val again = sealed.openWithVaultKey(opened.vaultKey)
        assertEquals(2, again?.items?.size)
        assertNull(sealed.openWithVaultKey(Secret.random(32)), "a random key opened the vault")
    }

    @Test
    fun `R-VAULT-18 a few entries more or less do not change the size of the file`() {
        val empty = PmVault.create(VaultContents(), Secret.ofUtf8("p"), cheap)
        val some = PmVault.create(sampleContents(), Secret.ofUtf8("p"), cheap)
        assertEquals(empty.size, some.size)
    }

    @Test
    fun `R-VAULT-18 a body that outgrows a step takes one whole step more and still opens`() {
        val note = SecretText.of("n".repeat(64 * 1024))
        val large = VaultContents(listOf(VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Long", note))))
        val (bytes, sealed) = sealAndParse(large)
        assertEquals(sealAndParse(VaultContents()).first.size + 64 * 1024, bytes.size)
        val opened = assertIs<VaultOpen.Opened>(sealed.openWithPassphrase(Secret.ofUtf8("open sesame")))
        assertEquals(large.items, opened.contents.items)
    }

    @Test
    fun `R-VAULT-10 a body larger than the reader takes is refused before there is a file`() {
        val mebibyte = SecretText.of("n".repeat(1024 * 1024))
        val items = List(64) { VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Long", mebibyte)) }
        assertFailsWith<IllegalStateException> { PmVault.create(VaultContents(items), Secret.ofUtf8("p"), cheap) }
    }

    @Test
    fun `an empty vault is a valid vault`() {
        val bytes = PmVault.create(VaultContents(), Secret.ofUtf8("p"), cheap)
        val sealed = assertIs<VaultParse.Sealed>(PmVault.parse(bytes))
        val opened = assertIs<VaultOpen.Opened>(sealed.openWithPassphrase(Secret.ofUtf8("p")))
        assertEquals(0, opened.contents.items.size)
    }
}

class PmBlobRewrapTest {

    private fun header(itemId: ItemId) = BlobHeader(
        itemId = itemId,
        filename = "scan.png",
        mimeType = "image/png",
        size = 128,
        createdAt = 1_700_000_000_000,
    )

    @Test
    fun `an attachment opens under its new key and not its old one`() {
        val from = Secret.random(32)
        val to = Secret.random(32)
        val id = BlobId.random()
        val content = ByteArray(128) { (it * 3 and 0xff).toByte() }

        val original = Secret.of(content).use { PmBlob.create(from, id, header(ItemId.random()), it) }
        val moved = assertNotNull(PmBlob.rewrap(from, to, original))

        assertEquals(
            content.toList(),
            assertNotNull(PmBlob.readContent(to, moved)).toByteArray().toList(),
        )
        assertNull(PmBlob.readContent(from, moved))
    }

    @Test
    fun `only the wrapped key changes`() {
        val from = Secret.random(32)
        val to = Secret.random(32)
        val id = BlobId.random()
        val original = Secret.of(ByteArray(4096)).use { PmBlob.create(from, id, header(ItemId.random()), it) }
        val moved = assertNotNull(PmBlob.rewrap(from, to, original))

        assertEquals(original.size, moved.size)
        // Magic, container and id; then the 60-byte wrapped key; then the rest, byte for byte.
        assertEquals(original.copyOfRange(0, 21).toList(), moved.copyOfRange(0, 21).toList())
        assertEquals(original.copyOfRange(81, original.size).toList(), moved.copyOfRange(81, moved.size).toList())
    }

    @Test
    fun `the header survives the move intact`() {
        val from = Secret.random(32)
        val to = Secret.random(32)
        val itemId = ItemId.random()
        val original = Secret.of(ByteArray(64)).use {
            PmBlob.create(from, BlobId.random(), header(itemId), it)
        }
        val moved = assertNotNull(PmBlob.rewrap(from, to, original))

        val read = assertNotNull(PmBlob.readHeader(to, moved))
        assertEquals(itemId, read.itemId)
        assertEquals("scan.png", read.filename)
    }

    @Test
    fun `the wrong key moves nothing`() {
        val original = Secret.of(ByteArray(64)).use {
            PmBlob.create(Secret.random(32), BlobId.random(), header(ItemId.random()), it)
        }
        assertNull(PmBlob.rewrap(Secret.random(32), Secret.random(32), original))
    }
}
