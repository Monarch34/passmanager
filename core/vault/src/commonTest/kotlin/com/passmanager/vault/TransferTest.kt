package com.passmanager.vault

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
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A clock that is always later than every timestamp used here. */
private const val Now = 1_800_000_000_000

private const val T0 = 1_700_000_000_000
private const val T1 = 1_700_000_100_000
private const val T2 = 1_700_000_200_000

class TransferTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    private class Device(val store: InMemoryVaultStore, val blobs: InMemoryBlobs, var session: VaultSession)

    private fun device(passphrase: String = TestPassphrase): Device {
        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()
        val session = Secret.ofUtf8(passphrase).use { Vault.create(store, blobs, it, cheap) }
        return Device(store, blobs, session)
    }

    private fun note(title: String, id: ItemId = ItemId.random(), at: Long = T0) = VaultItem(
        id = id,
        createdAt = T0,
        updatedAt = at,
        payload = ItemPayload.Note(title = title, notes = SecretText.of("secret of $title")),
    )

    private fun Device.exportWith(passphrase: String = OtherPassphrase) =
        Secret.ofUtf8(passphrase).use { session.export(it, cheap).file }

    private fun Device.read(file: ByteArray, passphrase: String = OtherPassphrase) =
        Secret.ofUtf8(passphrase).use { session.read(file, it, Now) }

    private fun Device.titles() = session.items.map { it.payload.title }.sorted()

    // ── The file itself ─────────────────────────────────────────────────────

    /**
     * More passes than the app's own exports ask for, in a memory small enough for a test:
     * a cost the owner has not seen before, not a slow one.
     */
    private val morePasses = Argon2Parameters(
        memoryKib = 8192,
        iterations = Argon2Parameters.Export.iterations + 1,
        parallelism = 1,
    )

    @Test
    fun `R-IMPORT-03 a file at or below the app's export cost opens without a question`() {
        val phone = device()
        phone.session.save(note("Bank"))
        assertIs<ImportRead.Ready>(phone.read(phone.exportWith())).discard()
    }

    @Test
    fun `R-IMPORT-03 a costlier file is not derived until the owner agrees to that cost`() {
        val phone = device()
        phone.session.save(note("Bank"))
        val file = Secret.ofUtf8(OtherPassphrase).use { phone.session.export(it, morePasses).file }
        val elsewhere = device()

        // Asked first, with the cost to show; a wrong passphrase cannot be told apart yet,
        // because nothing was derived.
        val asked = assertIs<ImportRead.NeedsConsent>(elsewhere.read(file))
        assertEquals(morePasses, asked.cost)
        assertIs<ImportRead.NeedsConsent>(elsewhere.read(file, "not the passphrase at all"))

        // A consent is to the cost that was shown, not to any cost.
        val other = morePasses.copy(iterations = morePasses.iterations + 1)
        assertIs<ImportRead.NeedsConsent>(
            Secret.ofUtf8(OtherPassphrase).use { elsewhere.session.readWithConsent(FileInMemory(file), it, Now, other) },
        )

        val ready = assertIs<ImportRead.Ready>(
            Secret.ofUtf8(OtherPassphrase).use { elsewhere.session.readWithConsent(FileInMemory(file), it, Now, asked.cost) },
        )
        ready.apply()
        assertEquals(listOf("Bank"), elsewhere.titles())
    }

    @Test
    fun `an export is a vault file that the device key does not open`() {
        val phone = device()
        phone.session.save(note("Bank"))
        val file = phone.exportWith()

        // Readable by the reader that already exists, which is the whole point of not
        // inventing a second format.
        assertIs<com.passmanager.format.VaultParse.Sealed>(com.passmanager.format.PmVault.parse(file))

        // And sealed under a key drawn for this file alone: an export is a snapshot, not a
        // spare key, so the vault's own passphrase must not open it.
        val elsewhere = device()
        assertIs<ImportRead.WrongPassphrase>(elsewhere.read(file, TestPassphrase))
    }

    @Test
    fun `a wrong passphrase and an edited file are one answer`() {
        val phone = device()
        phone.session.save(note("Bank"))
        val file = phone.exportWith()

        assertIs<ImportRead.WrongPassphrase>(phone.read(file, "not the passphrase"))

        val tampered = file.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 1).toByte()
        assertIs<ImportRead.WrongPassphrase>(phone.read(tampered))
    }

    @Test
    fun `a file that is not a vault says so before asking for a passphrase`() {
        val phone = device()
        assertIs<ImportRead.NotAVault>(phone.read("not a vault at all".encodeToByteArray()))
    }

    @Test
    fun `a truncated file is damaged rather than a wrong passphrase`() {
        val phone = device()
        phone.session.save(note("Bank"))
        val file = phone.exportWith()
        assertIs<ImportRead.Damaged>(phone.read(file.copyOf(file.size - 20)))
    }

    // ── The merge, case by case ─────────────────────────────────────────────

    @Test
    fun `re-importing your own export changes nothing`() {
        // The property that makes an export safe to keep: agreeing to it twice is the same
        // as agreeing to it once, and never costs an edit made since.
        val phone = device()
        phone.session.save(note("Bank"))
        val file = phone.exportWith()

        val read = assertIs<ImportRead.Ready>(phone.read(file))
        assertTrue(read.preview.isEmpty, "importing your own file proposed a change")
        assertEquals(0 to 0, read.preview.newerHere to read.preview.deletedHere)
        read.apply()
        assertEquals(listOf("Bank"), phone.titles())
    }

    @Test
    fun `an item the vault has never seen is added`() {
        val phone = device()
        phone.session.save(note("Bank"))
        val file = phone.exportWith()

        val other = device()
        other.session.save(note("Email"))
        val read = assertIs<ImportRead.Ready>(other.read(file))
        assertEquals(listOf("Bank"), read.preview.added.map { it.payload.title })
        read.apply()
        assertEquals(listOf("Bank", "Email"), other.titles())
    }

    @Test
    fun `R-FLOW-15 an import keeps the vault's entries in their order when it adds to them`() {
        val phone = device()
        val titles = List(40) { "Entry $it" }
        titles.forEach { phone.session.save(note(it)) }
        val other = device()
        other.session.save(note("From the file"))

        assertIs<ImportRead.Ready>(phone.read(other.exportWith())).apply()

        assertEquals(titles + "From the file", phone.session.items.map { it.payload.title })
    }

    @Test
    fun `R-IMPORT-11 the newer edit wins whichever side it is on and an older one in the file is counted`() {
        val id = ItemId.random()
        val phone = device()
        phone.session.save(note("Old name", id, at = T0))
        val stale = phone.exportWith()

        // The file is older than the vault: the vault keeps what it has.
        phone.session.save(note("New name", id, at = T2))
        assertIs<ImportRead.Ready>(phone.read(stale)).also {
            assertTrue(it.preview.isEmpty)
            assertEquals(1 to 0, it.preview.newerHere to it.preview.deletedHere)
            it.apply()
        }
        assertEquals(listOf("New name"), phone.titles())

        // And the other way round: a file newer than the vault replaces it.
        val fresh = phone.exportWith()
        val other = device()
        other.session.save(note("Old name", id, at = T0))
        assertIs<ImportRead.Ready>(other.read(fresh)).also {
            assertEquals(listOf("New name"), it.preview.replaced.map { item -> item.payload.title })
            it.apply()
        }
        assertEquals(listOf("New name"), other.titles())
    }

    @Test
    fun `R-IMPORT-11 an entry dated in the future is not counted as newer than its own copy in the file`() {
        val phone = device()
        phone.session.save(note("Bank", at = Now * 2))

        val read = assertIs<ImportRead.Ready>(phone.read(phone.exportWith()))

        assertEquals(0 to 0, read.preview.newerHere to read.preview.deletedHere)
        read.discard()
    }

    @Test
    fun `a file that simply omits an item does not delete it`() {
        // Absence is not an event. Only a tombstone removes anything.
        val phone = device()
        phone.session.save(note("Bank"))
        val file = phone.exportWith()

        val other = device()
        other.session.save(note("Email"))
        assertIs<ImportRead.Ready>(other.read(file)).apply()
        assertEquals(listOf("Bank", "Email"), other.titles())
    }

    @Test
    fun `a deletion recorded after the item was written removes it and names it`() {
        val id = ItemId.random()
        val source = device()
        source.session.save(note("Closed account", id, at = T0))
        source.session.delete(id, now = T2)
        val file = source.exportWith()

        val other = device()
        other.session.save(note("Closed account", id, at = T0))
        val read = assertIs<ImportRead.Ready>(other.read(file))
        // Named, not counted: this is the only outcome that destroys something the owner can
        // currently see, and there is no undo.
        assertEquals(listOf("Closed account"), read.preview.removed.map { it.payload.title })
        read.apply()
        assertEquals(emptyList(), other.titles())
    }

    @Test
    fun `an edit after a deletion beats the deletion`() {
        val id = ItemId.random()
        val source = device()
        source.session.save(note("Account", id, at = T0))
        source.session.delete(id, now = T1)
        val fileWithTombstone = source.exportWith()

        val other = device()
        // Edited here at T2, after the other copy deleted it at T1. An edit is the more
        // deliberate act and the more recent one.
        other.session.save(note("Account, still wanted", id, at = T2))
        assertIs<ImportRead.Ready>(other.read(fileWithTombstone)).also {
            assertTrue(it.preview.removed.isEmpty(), "a stale deletion removed a newer edit")
            it.apply()
        }
        assertEquals(listOf("Account, still wanted"), other.titles())
    }

    @Test
    fun `R-IMPORT-11 a deletion is not undone by importing a file made before it and is counted`() {
        // The resurrection window tombstones exist to close.
        val id = ItemId.random()
        val source = device()
        source.session.save(note("Account", id, at = T0))
        val beforeDeleting = source.exportWith()
        source.session.delete(id, now = T2)

        val read = assertIs<ImportRead.Ready>(source.read(beforeDeleting))
        assertTrue(read.preview.added.isEmpty(), "a deleted item came back")
        assertEquals(0 to 1, read.preview.newerHere to read.preview.deletedHere)
        read.apply()
        assertEquals(emptyList(), source.titles())
    }

    @Test
    fun `a forged future timestamp does not win every later comparison`() {
        val id = ItemId.random()
        val source = device()
        source.session.save(note("Forged", id, at = Now * 2))
        val file = source.exportWith()

        val other = device()
        other.session.save(note("Genuine", id, at = T0))
        assertIs<ImportRead.Ready>(other.read(file)).apply()
        // It wins once — its clamped time is `now`, which does beat a genuine older edit.
        assertEquals(listOf("Forged"), other.titles())

        // The point is that it is frozen at import rather than staying in the future: the
        // very next real edit beats it. Clamping only at comparison would have left it
        // winning against every edit forever.
        val survivor = other.session.items.single()
        assertTrue(survivor.updatedAt <= Now, "the forged time was stored unclamped")
    }

    @Test
    fun `a file that contradicts itself is folded rather than guessed at`() {
        // An identifier both present and deleted. The same rule that decides between the two
        // sides decides within one first, so no case downstream has to cope with it.
        val id = ItemId.random()
        val source = device()
        source.session.save(note("Present", id, at = T2))
        // Deleted earlier than it was written: the item is the later event and survives.
        source.session.delete(id, now = T0)
        source.session.save(note("Present", id, at = T2))
        val file = source.exportWith()

        val other = device()
        assertIs<ImportRead.Ready>(other.read(file)).apply()
        assertEquals(listOf("Present"), other.titles())
    }

    @Test
    fun `a merge never invents a payload`() {
        // Both sides are Banks with different histories. The winner must be exactly one of
        // them, not a combination neither device ever wrote.
        val id = ItemId.random()
        fun bank(password: String, history: List<String>, at: Long) = VaultItem(
            id = id, createdAt = T0, updatedAt = at,
            payload = ItemPayload.Bank(
                title = "Bank",
                password = SecretText.of(password),
                previousPasswords = history.map { SecretText.of(it) },
            ),
        )

        val source = device()
        source.session.save(bank("newer", listOf("b"), at = T2))
        val file = source.exportWith()

        val other = device()
        other.session.save(bank("older", listOf("a"), at = T0))
        assertIs<ImportRead.Ready>(other.read(file)).apply()

        val result = other.session.items.single().payload as ItemPayload.Bank
        assertEquals("newer", result.password.reveal { it })
        assertEquals(listOf("b"), result.previousPasswords.map { it.reveal { text -> text } })
    }

    // ── Attachments ─────────────────────────────────────────────────────────

    @Test
    fun `attachments travel with an export and arrive readable`() {
        val phone = device()
        val item = note("Passport")
        phone.session.save(item)
        val content = ByteArray(2048) { (it * 11 and 0xff).toByte() }
        Secret.of(content).use {
            phone.session.attach(item.id, "scan.png", "image/png", it, createdAt = T0)
        }
        val file = phone.exportWith()

        val other = device()
        val read = assertIs<ImportRead.Ready>(other.read(file))
        assertEquals(1, read.preview.attachmentsAdded)
        read.apply()

        val arrived = other.session.attachments(item.id).single()
        assertEquals("scan.png", arrived.filename)
        assertEquals(
            content.toList(),
            assertNotNull(other.session.openAttachment(arrived.id)).toByteArray().toList(),
        )
    }

    @Test
    fun `an attachment already held is not stored twice`() {
        val phone = device()
        val item = note("Passport")
        phone.session.save(item)
        Secret.of(ByteArray(512)).use {
            phone.session.attach(item.id, "scan.png", "image/png", it, createdAt = T0)
        }
        val file = phone.exportWith()

        val read = assertIs<ImportRead.Ready>(phone.read(file))
        assertEquals(0, read.preview.attachmentsAdded)
        read.apply()
        assertEquals(1, phone.blobs.list().size)
    }

    @Test
    fun `an attachment survives its item losing the merge`() {
        // The owner did not lose — only one of its payloads did. ItemId is unchanged by
        // supersession, so the attachment still has an owner.
        val id = ItemId.random()
        val source = device()
        source.session.save(note("Older", id, at = T0))
        Secret.of(ByteArray(256)).use {
            source.session.attach(id, "scan.png", "image/png", it, createdAt = T0)
        }
        val file = source.exportWith()

        val other = device()
        other.session.save(note("Newer", id, at = T2))
        assertIs<ImportRead.Ready>(other.read(file)).apply()

        assertEquals(listOf("Newer"), other.titles())
        assertEquals(1, other.session.attachments(id).size)
    }

    @Test
    fun `an attachment whose item is deleted by the merge is not imported`() {
        val id = ItemId.random()
        val source = device()
        source.session.save(note("Doomed", id, at = T0))
        Secret.of(ByteArray(256)).use {
            source.session.attach(id, "scan.png", "image/png", it, createdAt = T0)
        }
        val file = source.exportWith()

        val other = device()
        other.session.save(note("Doomed", id, at = T0))
        other.session.delete(id, now = T2)
        assertIs<ImportRead.Ready>(other.read(file)).apply()

        assertTrue(other.blobs.list().isEmpty(), "an attachment arrived for a deleted item")
    }

    @Test
    fun `a file missing an attachment it claims is refused whole`() {
        val phone = device()
        val item = note("Passport")
        phone.session.save(item)
        Secret.of(ByteArray(256)).use {
            phone.session.attach(item.id, "scan.png", "image/png", it, createdAt = T0)
        }
        val file = phone.exportWith()

        // Strip the last record. Everything left is authentic; the set is not what the body
        // says it is, and importing "most of" a backup silently is how someone finds out
        // years later that a scan is missing.
        val truncated = withoutLastRecord(file)
        val other = device()
        assertIs<ImportRead.Incomplete>(other.read(truncated))
    }

    // ── Damaged attachments ─────────────────────────────────────────────────

    /** An entry with two attachments, and the entry's id. */
    private fun Device.addTwoScans(): ItemId {
        val item = note("Passport")
        session.save(item)
        for (n in 1..2) Secret.of(ByteArray(256) { n.toByte() }).use {
            session.attach(item.id, "scan$n.png", "image/png", it, createdAt = T0 + n)
        }
        return item.id
    }

    private fun Device.export() = Secret.ofUtf8(OtherPassphrase).use { session.export(it, cheap) }

    private fun Device.ready(file: ByteArray) = assertIs<ImportRead.Ready>(read(file))

    /** How many of [id]'s attachments open, rather than only being listed. */
    private fun Device.openable(id: ItemId) =
        session.attachments(id).count { session.openAttachment(it.id)?.destroy() != null }

    /** One flipped bit at the end of an attachment: its details still open, its content does not. */
    private fun Device.damageFirstScan() {
        val id = blobs.files.keys.first()
        blobs.files[id] = flipped(blobs.files.getValue(id), blobs.files.getValue(id).size - 1)
    }

    private fun flipped(bytes: ByteArray, at: Int) = bytes.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }

    @Test
    fun `R-EXPORT-01 export says one was left out when an attachment cannot be read`() {
        val phone = device()
        phone.addTwoScans()
        phone.blobs.unreadable = phone.blobs.list().first()

        assertEquals(1, phone.export().attachmentsLeftOut)
    }

    @Test
    fun `R-EXPORT-01 export says one was left out when an attachment is damaged`() {
        val phone = device()
        phone.addTwoScans()
        phone.damageFirstScan()

        assertEquals(1, phone.export().attachmentsLeftOut)
    }

    @Test
    fun `R-EXPORT-01 export says none was left out when every attachment opens`() {
        val phone = device()
        phone.addTwoScans()

        assertEquals(0, phone.export().attachmentsLeftOut)
    }

    @Test
    fun `R-IMPORT-04 preview counts a damaged attachment when its content was altered in the file`() {
        val phone = device()
        phone.addTwoScans()
        val file = phone.exportWith()

        val preview = device().ready(flipped(file, file.size - 1)).preview

        assertEquals(1 to 1, preview.attachmentsAdded to preview.attachmentsDamaged)
    }

    @Test
    fun `R-IMPORT-04 preview counts a damaged attachment when its key was altered in the file`() {
        val phone = device()
        phone.addTwoScans()
        val file = phone.exportWith()
        // Past the record's own header, the magic, the version and the identifier.
        val insideWrappedKey = withoutLastRecord(file).size + 5 + 4 + 1 + 16 + 20

        val preview = device().ready(flipped(file, insideWrappedKey)).preview

        assertEquals(1 to 1, preview.attachmentsAdded to preview.attachmentsDamaged)
    }

    @Test
    fun `R-IMPORT-04 import writes no damaged attachment when the file carries one`() {
        val phone = device()
        phone.addTwoScans()
        val file = phone.exportWith()
        val other = device()

        other.ready(flipped(file, file.size - 1)).apply()

        assertEquals(1, other.blobs.list().size)
    }

    @Test
    fun `R-IMPORT-04 preview counts no damaged attachment when the vault holds it whole`() {
        val phone = device()
        phone.addTwoScans()
        val file = phone.exportWith()

        assertEquals(0, phone.ready(flipped(file, file.size - 1)).preview.attachmentsDamaged)
    }

    @Test
    fun `R-IMPORT-05 import repairs a damaged attachment when the backup carries it whole`() {
        val phone = device()
        val id = phone.addTwoScans()
        val file = phone.exportWith()
        phone.damageFirstScan()

        phone.ready(file).apply()

        assertEquals(2, phone.openable(id))
    }

    @Test
    fun `R-IMPORT-06 import completes when the same file is imported again after an interruption`() {
        val phone = device()
        val id = phone.addTwoScans()
        val file = phone.exportWith()
        val other = device()
        other.blobs.writesLeft = 1
        assertFailsWith<IllegalStateException> { other.ready(file).apply() }
        other.blobs.writesLeft = Int.MAX_VALUE

        other.ready(file).apply()

        assertEquals(2, other.openable(id))
    }

    @Test
    fun `R-IMPORT-07 reading a backup still answers when the vault is locked meanwhile`() {
        val phone = device()
        phone.addTwoScans()
        val file = phone.exportWith()
        phone.blobs.beforeRead = {
            phone.session.lock()
            error("the device is going to sleep")
        }

        assertIs<ImportRead.Ready>(phone.read(file))
    }

    @Test
    fun `R-FLOW-06 applying an import reads no attachment when the preview has checked them`() {
        val phone = device()
        phone.addTwoScans()
        val read = phone.ready(phone.exportWith())
        var reads = 0
        phone.blobs.beforeRead = { reads++ }

        read.apply()

        assertEquals(0, reads)
    }

    // ── What an interrupted write leaves ────────────────────────────────────

    @Test
    fun `R-ATTACH-07 unlock sweep removes a file when its attachment was never finished`() {
        val phone = device()
        phone.blobs.unfinished += "0badc0de.writing"

        phone.session.sweepOrphanedAttachments()

        assertTrue(phone.blobs.unfinished.isEmpty())
    }

    @Test
    fun `R-ATTACH-07 deleting the vault removes a file when its attachment was never finished`() {
        val phone = device()
        phone.blobs.unfinished += "0badc0de.writing"

        Vault.destroy(phone.store, phone.blobs)

        assertTrue(phone.blobs.unfinished.isEmpty())
    }

    /** Drops the final record, leaving every remaining record intact and authentic. */
    private fun withoutLastRecord(file: ByteArray): ByteArray {
        var offset = 31
        val slots = file[offset].toInt() and 0xff
        offset += 1
        repeat(slots) {
            val length = ((file[offset + 1].toInt() and 0xff) shl 8) or (file[offset + 2].toInt() and 0xff)
            offset += 3 + length
        }
        var lastStart = offset
        while (offset < file.size) {
            lastStart = offset
            var length = 0L
            for (i in 1..4) length = (length shl 8) or (file[offset + i].toLong() and 0xff)
            offset += 5 + length.toInt()
        }
        return file.copyOf(lastStart)
    }

    // ── Using it wrongly ────────────────────────────────────────────────────

    @Test
    fun `an import cannot be applied twice`() {
        val phone = device()
        phone.session.save(note("Bank"))
        val file = phone.exportWith()
        val read = assertIs<ImportRead.Ready>(phone.read(file))
        read.apply()
        assertFailsWith<IllegalStateException> { read.apply() }
    }

    @Test
    fun `discarding an import changes nothing`() {
        val phone = device()
        phone.session.save(note("Bank"))
        val file = phone.exportWith()

        val other = device()
        assertIs<ImportRead.Ready>(other.read(file)).discard()
        assertEquals(emptyList(), other.titles())
    }

    @Test
    fun `an export of a locked vault is refused`() {
        val phone = device()
        phone.session.lock()
        assertFailsWith<IllegalStateException> { Secret.ofUtf8("x").use { phone.session.export(it, cheap) } }
    }

    @Test
    fun `nothing readable survives in the file for the wrong key`() {
        val phone = device()
        phone.session.save(note("Extremely Secret Bank"))
        val file = phone.exportWith()
        assertFalse(file.decodeToString().contains("Extremely Secret Bank"))
    }
}

class ChangePassphraseTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    private fun open(): Pair<InMemoryVaultStore, VaultSession> {
        val store = InMemoryVaultStore()
        val session = Secret.ofUtf8("first passphrase")
            .use { Vault.create(store, InMemoryBlobs(), it, cheap) }
        return store to session
    }

    private fun VaultSession.change(from: String, to: String) =
        Secret.ofUtf8(from).use { current ->
            Secret.ofUtf8(to).use { next -> changePassphrase(current, next, cheap) }
        }

    @Test
    fun `the new passphrase opens the vault and the old one stops`() {
        val (store, session) = open()
        session.save(
            VaultItem(
                id = ItemId.random(),
                createdAt = 1_700_000_000_000,
                updatedAt = 1_700_000_000_000,
                payload = ItemPayload.Note(title = "Kept", notes = SecretText.of("still here")),
            ),
        )
        assertTrue(session.change("first passphrase", "second passphrase"))

        val reopened = Secret.ofUtf8("second passphrase")
            .use { Vault.unlock(store, InMemoryBlobs(), it) }
        assertIs<UnlockResult.Unlocked>(reopened)
        assertEquals("Kept", reopened.session.items.single().payload.title)

        assertIs<UnlockResult.WrongPassphrase>(
            Secret.ofUtf8("first passphrase").use { Vault.unlock(store, InMemoryBlobs(), it) },
        )
    }

    @Test
    fun `the wrong current passphrase changes nothing`() {
        // An unlocked phone on a desk must not be enough to lock its owner out.
        val (store, session) = open()
        assertFalse(session.change("not the passphrase", "second passphrase"))

        assertIs<UnlockResult.Unlocked>(
            Secret.ofUtf8("first passphrase").use { Vault.unlock(store, InMemoryBlobs(), it) },
        )
    }

    @Test
    fun `the vault key survives so a second way in keeps working`() {
        // The whole point of the two-key model: a copy of the vault key held behind a
        // biometric gate must still open the vault after a passphrase change, without being
        // registered again.
        val (store, session) = open()
        val keptKey = session.useVaultKey { Secret.of(it.toByteArray()) }
        assertTrue(session.change("first passphrase", "second passphrase"))

        assertIs<UnlockResult.Unlocked>(
            Vault.unlockWithVaultKey(store, InMemoryBlobs(), keptKey),
        )
    }

    @Test
    fun `the salt changes so work against the old passphrase does not carry over`() {
        val (store, session) = open()
        val before = store.bytes!!.copyOfRange(15, 31)
        assertTrue(session.change("first passphrase", "second passphrase"))
        val after = store.bytes!!.copyOfRange(15, 31)
        assertNotEquals(before.toList(), after.toList())
    }

    @Test
    fun `attachments are not touched by a passphrase change`() {
        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()
        val session = Secret.ofUtf8("first passphrase").use { Vault.create(store, blobs, it, cheap) }
        val item = VaultItem(
            id = ItemId.random(),
            createdAt = 1_700_000_000_000,
            updatedAt = 1_700_000_000_000,
            payload = ItemPayload.Note(title = "Passport", notes = SecretText.Empty),
        )
        session.save(item)
        val content = ByteArray(512) { (it and 0xff).toByte() }
        val stored = Secret.of(content).use {
            session.attach(item.id, "scan.png", "image/png", it, createdAt = 1_700_000_000_000)
        }
        val bytesBefore = blobs.read(stored.id).toList()

        assertTrue(
            Secret.ofUtf8("first passphrase").use { current ->
                Secret.ofUtf8("second passphrase").use { next ->
                    session.changePassphrase(current, next, cheap)
                }
            },
        )

        // Not one byte, because the vault key they are wrapped under did not change.
        assertEquals(bytesBefore, blobs.read(stored.id).toList())
        assertEquals(
            content.toList(),
            assertNotNull(session.openAttachment(stored.id)).toByteArray().toList(),
        )
    }
}
