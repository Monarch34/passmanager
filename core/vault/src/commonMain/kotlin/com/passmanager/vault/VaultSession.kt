package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.hash.sha256
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.item.secretFields
import com.passmanager.domain.password.PassphrasePolicy
import com.passmanager.domain.password.PassphraseTooShort
import com.passmanager.domain.text.foldForSearch
import com.passmanager.format.BlobHeader
import com.passmanager.format.BlobId
import com.passmanager.format.PmBlob
import com.passmanager.format.PmVault
import com.passmanager.format.VaultBody
import com.passmanager.format.VaultContents
import com.passmanager.format.VaultOpen
import com.passmanager.format.VaultParse
import com.passmanager.format.VaultSource
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * An open vault: the key, the items, and what it means to change one.
 *
 * The vault key is held here for exactly as long as the vault is unlocked, and destroying it
 * is what [lock] means. Holding it is what makes an edit cheap — a save re-seals under the
 * key already in hand rather than deriving it again, so editing an entry costs no Argon2 and
 * the application can never be manoeuvred into asking for the passphrase a second time.
 *
 * Everything here is shared. Android and iOS differ only in where the bytes are kept, which
 * is [VaultFileStore]'s business.
 *
 * Another session may write the same file: a second window, a second process, or a session
 * left open on an old copy. Every change is therefore replayed against what is on disk while
 * both locks are held (ADR-0006), and the in-memory list afterwards is what is on disk.
 *
 * What is on disk never goes back (ADR-0014 §2). Every write numbers the body one past the
 * one it read; a file with a lower number than this session has seen is an older copy put
 * back, and the session locks rather than write over it ([VaultRolledBack]). Without that, a
 * copy from before a passphrase change would open with the key in hand, and the next save
 * would seal every new item under the old passphrase.
 */
@OptIn(ExperimentalEncodingApi::class)
public class VaultSession internal constructor(
    private val store: VaultFileStore,
    private val blobs: BlobFileStore,
    private val vaultKey: Secret,
    private var contents: VaultContents,
    /** SHA-256 of the bytes this session last read or wrote; a mismatch means someone else wrote. */
    private var seen: ByteArray,
    /** Where this device remembers the highest generation it opened; null on iOS until F7. */
    private val freshness: FreshnessRecord? = null,
    /** Puts the copy this session was opened from in the place of the vault's file; null when that file opened. */
    private var repair: (() -> Unit)? = null,
) {

    /** The vault's file was damaged or gone, and this is its copy. The owner is told (R-VAULT-19). */
    public val openedFromCopy: Boolean = repair != null

    private val guard = newThreadLock()

    /** This vault's name in [freshness]: [Vault.idOf] its key. */
    internal val vaultId: String = Vault.idOf(vaultKey)

    /** The highest generation this session has read or written. The file never goes below it. */
    private var highest: Long = contents.generation

    /** The generation of the file this session was opened on. */
    internal val generationOnOpen: Long = contents.generation

    /**
     * False when the owner chose to open an older copy (ADR-0014 §4): the attachments of the
     * items it lacks are not orphans of this copy's making, and are not swept. Nor in a session
     * opened from the second copy, which can be one save behind.
     */
    private var sweeps: Boolean = repair == null

    /**
     * Whose each attachment is, by its identifier, once its header has been read. The answer is
     * sealed in the file and an identifier is never given to another one, so it cannot go stale.
     */
    private val owners = HashMap<String, ItemId>()

    @Volatile
    public var isLocked: Boolean = false
        private set

    public val items: List<VaultItem> get() = guard.withLock { contents.items }

    /**
     * What this vault knows has been deleted, and when.
     *
     * An identifier and a time, never a title or a category: a record naming what was deleted
     * would outlive the item it names, which is the opposite of deleting it.
     */
    public val deletions: List<VaultBody.Deletion> get() = guard.withLock { contents.deletions }

    /**
     * Reloads when another session has written the file since this one last looked, and says
     * whether it did.
     */
    public fun refresh(): Boolean = guard.withLock {
        requireOpen()
        if (repair != null) return false
        // No file lock: a store replaces the file whole, so a read sees one version or the other.
        val bytes = store.read()
        val hash = sha256(bytes)
        if (hash.contentEquals(seen)) return false
        contents = notOlder(openFromDisk(bytes))
        seen = hash
        true
    }

    /**
     * Inserts or replaces by identity, then writes the whole vault.
     *
     * There is no partial write. The container is one sealed document, so changing one entry
     * and changing all of them cost the same, and a save that only rewrote part of it would
     * be a second code path producing files the reader has never seen.
     */
    public fun save(item: VaultItem): Unit = save { listOf(item) }

    /**
     * The same for what is in more than one entry: [change] is given the entries as they are on
     * disk and answers those to insert or replace. All of them are written, or none.
     */
    public fun save(change: (List<VaultItem>) -> List<VaultItem>): Unit = exclusive { sealed ->
        val saved = change(contents.items).associateBy { it.id }
        val known = contents.items.mapTo(HashSet()) { it.id }
        val updated = contents.items.map { saved[it.id] ?: it } + saved.values.filter { it.id !in known }
        // An item that exists is not a deleted item. Only an import can bring an identifier
        // back from the dead, and when it does, the tombstone has to go with it or the next
        // merge would remove what was just restored.
        persist(sealed, updated, contents.deletions.filterNot { it.id in saved })
    }

    /**
     * Removes an item and records that it was removed.
     *
     * The tombstone is the whole reason this takes a clock. Deleting an item destroys the
     * fact that it ever existed, so the only moment the deletion can be written down is this
     * one — and without it, importing any file taken before the deletion brings the item
     * back. The container has carried a place for these since the first version precisely so
     * that the 2.0 era would be covered retroactively once anything merges.
     *
     * [now] is passed in rather than read here for the same reason every other time in this
     * module is: common Kotlin has no clock, and a vault's timestamps are the platform's to
     * supply.
     */
    public fun delete(id: ItemId, now: Long): Unit = exclusive { sealed ->
        val doomed = attachments(id)
        // The vault first, the attachments second. A crash between the two leaves files
        // nothing points at, which the next unlock sweeps up; the other order would delete
        // an attachment and then fail to remove the item that still claims it.
        persist(
            sealed,
            contents.items.filterNot { it.id == id },
            // At most one tombstone per identifier. Deleting, importing the item back, and
            // deleting it again must not leave two.
            contents.deletions.filterNot { it.id == id } + VaultBody.Deletion(id, now),
        )
        for (attachment in doomed) blobs.delete(attachment.id)
    }

    /**
     * Full-text search across everything an item holds, secrets included, with the single
     * exception named in `SearchText`: a card's security code is three digits and would match
     * a substring of most card and account numbers in the vault.
     *
     * This is not a feature bolted on top of the one-document design; it is what falls out
     * of it. The whole vault is already decrypted, so searching a password or a line of
     * notes costs nothing extra — and it fixes a real version 1 defect, where an entry could
     * not be found by its username because only the title and address were matched.
     */
    public fun search(query: String): List<VaultItem> = guard.withLock {
        requireOpen()
        val needle = query.trim().foldForSearch()
        if (needle.isEmpty()) return contents.items
        contents.items.filter { it.matchesSearch(needle) }
    }

    // -- Attachments ---------------------------------------------------------

    /**
     * The attachments belonging to an item.
     *
     * Every attachment names its item rather than the item listing its attachments: an
     * attachment cannot be orphaned by an edit to the item it belongs to, because the item does
     * not know about it. The price is that only the attachments themselves say whose they are.
     * It is paid once in a session, by the sweep at unlock, and remembered ([owners]); after
     * that only this item's own headers are read (R-ATTACH-09).
     */
    public fun attachments(itemId: ItemId): List<Attachment> = guard.withLock {
        requireOpen()
        blobs.list().mapNotNull { id ->
            if (ownerOf(id) == itemId) headerOf(id)?.toAttachment(id) else null
        }.sortedBy { it.createdAt }
    }

    /**
     * Seals [content] as a new attachment on [itemId].
     *
     * The vault itself is not touched. Attaching a file to an entry rewrites no passwords
     * and cannot corrupt the vault, which is the whole reason attachments are their own
     * files.
     */
    public fun attach(
        itemId: ItemId,
        filename: String,
        mimeType: String,
        content: Secret,
        createdAt: Long,
        thumbnail: ByteArray? = null,
    ): Attachment = exclusive {
        // Checked against the file, not this session's copy: the item may have been deleted
        // in another window since this one last looked.
        require(contents.items.any { it.id == itemId }) { "no such item" }
        require(content.size <= PmBlob.MaxContentSize) {
            "an attachment is " + content.size + " bytes; the limit is " + PmBlob.MaxContentSize
        }
        require(attachments(itemId).size < MaxAttachmentsPerItem) {
            "an item may have at most " + MaxAttachmentsPerItem + " attachments"
        }

        val id = BlobId.random()
        val header = BlobHeader(
            itemId = itemId,
            filename = filename,
            mimeType = mimeType,
            size = content.size.toLong(),
            createdAt = createdAt,
            // Encoded here rather than by each application, so that both reach the same
            // bytes and neither has to know that the header is JSON. The size bound is the
            // point: a listing reads every attachment's header, so a thumbnail nobody
            // limited would turn opening one item into reading megabytes.
            thumbnail = thumbnail
                ?.takeIf { it.isNotEmpty() && it.size <= MaxThumbnailSize }
                ?.let { Base64.encode(it) },
        )
        blobs.write(id.hex, PmBlob.create(vaultKey, id, header, content))
        header.toAttachment(id.hex)
    }

    /** Decrypts an attachment. The caller owns the result and must destroy it. */
    public fun openAttachment(id: String): Secret? = guard.withLock {
        requireOpen()
        val bytes = recordOf(id) ?: return null
        PmBlob.readContent(vaultKey, bytes)
    }

    public fun deleteAttachment(id: String): Unit = exclusive {
        blobs.delete(id)
    }

    /**
     * Removes attachments whose item no longer exists.
     *
     * Deleting an item rewrites the vault first and unlinks its attachments second, so a
     * crash in between leaves files nobody points at. That order is deliberate — the reverse
     * would lose an attachment the user still owns — and this is the other half of it: inert
     * leftovers are swept up on the next unlock, never during one.
     *
     * Only under both locks and against the items on disk: a session that has not yet seen
     * an item another one just added would otherwise take its attachments for orphans.
     */
    public fun sweepOrphanedAttachments(): Unit = exclusive { sweepUnderLock() }

    private fun sweepUnderLock() {
        blobs.sweepUnfinished()
        if (!sweeps) return
        val live = contents.items.map { it.id }.toHashSet()
        for (id in blobs.list()) {
            val owner = ownerOf(id) ?: continue
            if (owner !in live) blobs.delete(id)
        }
    }

    private fun ownerOf(id: String): ItemId? =
        owners[id] ?: headerOf(id)?.itemId?.also { owners[id] = it }

    /** Reads only as much of an attachment as its details need. */
    private fun headerOf(id: String): BlobHeader? {
        val prefix = runCatching { blobs.readPrefix(id, PmBlob.HeaderPrefixSize) }.getOrNull()
            ?: return null
        return PmBlob.readHeader(vaultKey, prefix)
    }

    /** An attachment's whole file, sealed; null when the disk will not give it back. */
    private fun recordOf(id: String): ByteArray? = runCatching { blobs.read(id) }.getOrNull()

    /**
     * Which of [ids] this device holds whole. A damaged one does not count as held, so an import
     * puts a whole copy in its place (R-IMPORT-05).
     *
     * A session locked meanwhile holds none, and says so rather than throwing: this runs after a
     * derivation the owner may have locked the vault during, and applying refuses anyway.
     */
    internal fun heldWhole(ids: List<String>): Set<String> = ids.filterTo(HashSet()) { id ->
        guard.withLock { !isLocked && recordOf(id)?.let { ownerIfWhole(vaultKey, it) } != null }
    }

    // -- Leaving the device, and coming back ---------------------------------

    /**
     * The whole vault as one file, sealed under [passphrase] and nothing else.
     *
     * The key inside is drawn for this file alone. Nothing about the export can open the
     * vault it came from, and nothing about the vault can open the export — which is the
     * point: an export is a snapshot, not a spare key, so losing one costs what was in it
     * and no more.
     *
     * Attachments travel with it. Each is moved by rewrapping sixty bytes rather than by
     * re-encrypting it, so an export of a vault full of scans costs one AES block per scan
     * plus the copy.
     *
     * Each is opened first, to see that it is whole. One that is not stays out and is counted in
     * what this returns: the file's manifest names what it does carry, so nothing later could
     * tell that anything is missing.
     *
     * The file goes to [out] a piece at a time and is never in memory whole: a vault's scans can
     * be larger than the phone's heap. When this throws, what [out] was given is not a backup.
     *
     * The snapshot — the items, and which attachments there are — is taken under the vault's
     * locks, so it is what is on disk; the export key's derivation runs after, holding neither.
     *
     * [passphrase] is chosen here, so it is held to [PassphrasePolicy.MinLength] (ADR-0012).
     * [maxBytes] is what a restore accepts: a backup past it could never be put back (R-EXPORT-03).
     *
     * @return how many attachments the file does not carry because they are damaged on this
     *   device. The owner is told that number (R-EXPORT-01).
     */
    @Throws(PassphraseTooShort::class, BackupTooLarge::class, AttachmentDeleted::class, IllegalStateException::class)
    public fun export(
        passphrase: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Export,
        maxBytes: Int = MaxImportBytes,
        out: (ByteArray) -> Unit,
    ): Int {
        requireOpen()
        PassphrasePolicy.require(passphrase)
        val (snapshot, ids) = try {
            exclusive { contents to blobs.list() }
        } catch (e: Exception) {
            // The vault's file cannot be repaired: a backup is what the owner needs now, and what
            // was opened from the copy is all there is.
            if (repair == null || isLocked) throw e
            contents to blobs.list()
        }

        var size = 0L
        fun count(bytes: Int) {
            size += bytes
            if (size > maxBytes) throw BackupTooLarge()
        }
        var leftOut = 0
        PmVault.export(
            // An export is its own file with its own key: no generation (ADR-0014 §1).
            snapshot.withGeneration(0),
            passphrase,
            parameters,
            carried = {
                // The lock is taken once an attachment, not once for all of them: each is
                // decrypted here, and locking the vault must not wait for the whole backup.
                val whole = ids.filter { id ->
                    val record = guard.withLock {
                        requireOpen()
                        recordOf(id)?.takeIf { ownerIfWhole(vaultKey, it) != null }
                    }
                    if (record != null) count(record.size)
                    record != null
                }
                if (whole.size > PmVault.MaxAttachmentRecords) throw BackupTooLarge()
                // One deleted since the snapshot was not left out for being damaged.
                leftOut = (ids - whole.toSet()).intersect(blobs.list().toSet()).size
                // Counted again as it is written, now with the entries and the framing.
                size = 0
                whole
            },
            attachment = { id, exportKey ->
                guard.withLock {
                    requireOpen()
                    recordOf(id)?.let { PmBlob.rewrap(vaultKey, exportKey, it) }
                } ?: if (id in blobs.list()) error("an attachment can no longer be read") else throw AttachmentDeleted()
            },
        ) {
            count(it.size)
            out(it)
        }
        guard.withLock { requireOpen() }
        return leftOut
    }

    /** The same, as one array, for an application that keeps the whole file in memory. */
    @Throws(PassphraseTooShort::class, BackupTooLarge::class, AttachmentDeleted::class, IllegalStateException::class)
    public fun export(
        passphrase: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Export,
    ): ExportedVault {
        val pieces = ArrayList<ByteArray>()
        val leftOut = export(passphrase, parameters, out = { pieces += it })
        val file = ByteArray(pieces.sumOf { it.size })
        var at = 0
        for (piece in pieces) {
            piece.copyInto(file, at)
            at += piece.size
        }
        return ExportedVault(file, attachmentsLeftOut = leftOut)
    }

    /**
     * Replaces the passphrase, keeping every other way in.
     *
     * [current] is required even though the vault is already open, and that is the point: an
     * unlocked phone left on a desk must not be enough to lock its owner out of their own
     * vault. Verifying it costs a full derivation, which is the same cost as an unlock and is
     * worth paying once.
     *
     * The vault key does not change, so a copy held behind a biometric gate still opens the
     * vault afterwards and does not have to be registered again. Returns false when [current]
     * does not open this vault, and changes nothing in that case.
     *
     * Both derivations run holding no lock. The items are sealed afterwards, under both
     * locks, from what is on disk then — so an item another window saved during the seconds
     * of derivation is in the re-sealed vault (ADR-0006 §2).
     *
     * [next] is held to [PassphrasePolicy.MinLength] before anything is derived; [current] is
     * not, because a vault made under an earlier floor must still be able to leave it (ADR-0012).
     */
    @Throws(PassphraseTooShort::class)
    public fun changePassphrase(
        current: Secret,
        next: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Default,
    ): Boolean {
        requireOpen()
        PassphrasePolicy.require(next)
        // The passphrase is tried on the file, which has to be the vault for that.
        if (repair != null) exclusive { }
        val sealed = PmVault.parse(store.read()) as? VaultParse.Sealed
            ?: error("the vault on disk is no longer readable")
        when (val opened = sealed.openWithPassphrase(current)) {
            VaultOpen.Unopenable -> return false
            // Opening yields a second copy of the key this session already holds. It is not
            // needed and must not be kept.
            is VaultOpen.Opened -> opened.vaultKey.destroy()
        }
        val prepared = PmVault.deriveRekey(next, parameters)
        try {
            exclusive { commit(contents) { prepared.seal(it, vaultKey) } }
        } finally {
            prepared.destroy()
        }
        return true
    }

    /**
     * Reads a file and says what importing it would do, without doing any of it.
     *
     * [now] is the clock the file's timestamps are clamped against. A file cannot be trusted
     * about when its own contents were written, and one claiming next century would otherwise
     * win every comparison it ever took part in.
     */
    public fun read(file: ByteArray, passphrase: Secret, now: Long): ImportRead {
        requireOpen()
        return Transfer.read(this, PmVault.parse(file), passphrase, now, consented = null)
    }

    /**
     * The same, for a file that is not in memory: at most one of its attachments is at a time.
     * [source] is read again when the import is applied, and must stay readable until then.
     */
    public fun read(source: VaultSource, passphrase: Secret, now: Long): ImportRead {
        requireOpen()
        return Transfer.read(this, PmVault.parse(source), passphrase, now, consented = null)
    }

    /** [read], after the owner agreed to derive at [cost] ([ImportRead.NeedsConsent]). */
    public fun readWithConsent(source: VaultSource, passphrase: Secret, now: Long, cost: Argon2Parameters): ImportRead {
        requireOpen()
        return Transfer.read(this, PmVault.parse(source), passphrase, now, consented = cost)
    }

    internal fun contentsForMerge(): VaultContents = guard.withLock { contents }

    /**
     * Merges [file] into the vault as it is on disk now, writes it, then moves in the
     * attachments that came with the file.
     *
     * The merge is worked out again here rather than taken from the preview: another session
     * may have saved since the preview was shown, and a merge computed before that save would
     * write over it.
     *
     * The vault first, exactly as [delete] does it and for the same reason: a crash between
     * the two leaves attachments nothing points at, which the next unlock sweeps up. The
     * other order would leave the vault claiming attachments that are not there.
     *
     * Moving an attachment in needs this vault's key only for the few bytes that wrap its own,
     * so those are made first, all of them. The files themselves, gigabytes at most, are then
     * written with the vault free to be locked, and changed: neither waits for them, and neither
     * stops them (R-IMPORT-08). [afterEntries] runs between the two.
     */
    internal fun applyImport(file: OpenedFile, afterEntries: () -> Unit) {
        val (salt, moving) = exclusive { sealed ->
            val merged = Merge.of(contents, file.contents, file.now)
            // What was whole at the preview and is still there. Opening them all again here would
            // make drawing and locking wait for it.
            val incoming = Transfer.incoming(file, file.held intersect blobs.list().toSet(), merged)
            persistContents(sealed, merged.contents)
            // An import brings tombstones with it, and one of them may name an item this device
            // still had. Its attachments are now orphans.
            sweepUnderLock()
            sealed.descriptor.salt to incoming.mapNotNull { attachment ->
                PmBlob.rewrap(file.key, vaultKey, attachment.record.readPrefix())?.let { attachment to it }
            }
        }
        afterEntries()
        var sincePause = TimeSource.Monotonic.markNow()
        for ((attachment, prefix) in moving) {
            // Whoever waits for the file looks for it only now and then, and would hardly ever
            // find it free between two attachments.
            if (sincePause.elapsedNow() > LongestTurn) {
                pauseThread(PauseMillis)
                sincePause = TimeSource.Monotonic.markNow()
            }
            val record = attachment.record.read()
            prefix.copyInto(record)
            try {
                fileLocked {
                    // Every vault has a salt of its own, and one made in this one's place could not
                    // open what is wrapped for it. A new passphrase draws a new salt too: then the
                    // rest of the attachments wait for the backup to be restored again.
                    val here = PmVault.parse(store.read()) as? VaultParse.Sealed
                    check(here?.descriptor?.salt.contentEquals(salt)) { "the vault was replaced while the backup was restored" }
                    blobs.write(attachment.id, record)
                }
            } catch (busy: VaultBusy) {
                // Which says that nothing was written. By now something was.
                throw IllegalStateException("the vault was busy before every attachment was in", busy)
            }
        }
        if (moving.isNotEmpty()) dropOrphansOf(moving.map { it.first })
    }

    /** Deletes those of [restored] whose entry was deleted while they were being written. */
    private fun dropOrphansOf(restored: List<IncomingAttachment>) {
        try {
            exclusive {
                val live = contents.items.map { it.id }.toHashSet()
                for (attachment in restored) if (attachment.itemId !in live) blobs.delete(attachment.id)
            }
        } catch (replaced: VaultReplaced) {
            // This session is locked for it, and the application has to hear why.
            throw replaced
        } catch (_: IllegalStateException) {
            // Locked meanwhile, or busy: the next unlock sweeps them up.
        }
    }

    /**
     * Hands the vault key to a second unlock path so it can be stored behind a keystore or
     * a biometric gate.
     *
     * This is the only way out of the session for the key, and it is scoped rather than
     * returned: whatever registers a new way in gets the key for the length of a call and
     * cannot keep it. Adding an unlock path is exactly what the two-key model is for, so
     * refusing to expose the key at all would not make the design safer, only make the
     * second path impossible.
     */
    public fun <R> useVaultKey(block: (Secret) -> R): R = guard.withLock {
        requireOpen()
        block(vaultKey)
    }

    /**
     * Destroys the key. The session is spent afterwards and every method throws.
     *
     * Waits for a change in progress: destroying the key while a save seals with it would
     * write a vault sealed under a half-wiped key. A commit is short and holds no Argon2, and
     * a passphrase change or export still deriving finds the session locked when it reaches
     * its commit, and writes nothing (ADR-0006 §3).
     */
    public fun lock(): Unit = guard.withLock {
        if (!isLocked) {
            vaultKey.destroy()
            // Every secret field the session holds, erased (ADR-0013 §3). A holder that kept
            // an item past the lock finds its secrets destroyed, not readable; the holders
            // drop their lists on the `locked` event, before this runs.
            for (item in contents.items) for (field in item.payload.secretFields()) field.destroy()
            contents = VaultContents()
            owners.clear()
            isLocked = true
        }
    }

    /**
     * Runs a change under both locks, against the vault as it is on disk.
     *
     * The in-process lock first, then the file's. With both held nobody else can write, so
     * the file is read once, this session catches up with it if someone else wrote, and
     * [block] changes the contents that are on disk now — never an older copy of them.
     */
    private inline fun <R> exclusive(block: (VaultParse.Sealed) -> R): R = guard.withLock {
        requireOpen()
        fileLocked {
            mend()
            block(catchUp())
        }
    }

    private inline fun <R> fileLocked(block: () -> R): R {
        val held = when (val attempt = store.lock(LockTimeoutMillis)) {
            is VaultLockAttempt.Acquired -> attempt.lock
            VaultLockAttempt.TimedOut -> throw VaultBusy()
        }
        try {
            return block()
        } finally {
            held.release()
        }
    }

    /** The file has to be the vault again before anything reads it. Only under the file's lock. */
    private fun mend() {
        repair?.invoke()
        repair = null
    }

    /** Reads the file and, when another session wrote it, reloads the contents from it. */
    private fun catchUp(): VaultParse.Sealed {
        val bytes = store.read()
        val sealed = PmVault.parse(bytes) as? VaultParse.Sealed
            ?: error("the vault on disk is no longer readable")
        val hash = sha256(bytes)
        if (!hash.contentEquals(seen)) {
            contents = notOlder(openSealed(sealed))
            seen = hash
        }
        return sealed
    }

    /**
     * [next], read from disk, unless it is older than what this session has seen: then the
     * session locks and changes nothing (ADR-0014 §2).
     */
    private fun notOlder(next: VaultContents): VaultContents {
        if (next.generation < highest) {
            lock()
            throw VaultRolledBack()
        }
        highest = next.generation
        remember()
        return next
    }

    /**
     * Tells the device's record what this session has seen. Best effort: the vault is already
     * written when this runs, and failing the save over a record that could not be updated
     * would report a change as lost that was kept.
     */
    internal fun remember() {
        val record = freshness ?: return
        record.record(vaultId, highest)
    }

    /** The owner chose this older copy (ADR-0014 §3): remember it, and sweep nothing. */
    internal fun openAsOlderCopy(): Unit = guard.withLock {
        requireOpen()
        sweeps = false
        adopt()
    }

    /** This is the vault from now on: nothing is written, and nothing remembered, before. */
    internal fun adopt() {
        try {
            if (repair != null) fileLocked { mend() }
        } catch (_: Exception) {
            // A disk that is full or failing. The vault can be read, and the next change tries again.
        }
        remember()
    }

    private fun openFromDisk(bytes: ByteArray): VaultContents = openSealed(
        PmVault.parse(bytes) as? VaultParse.Sealed ?: error("the vault on disk is no longer readable"),
    )

    /**
     * The key never changes for a vault, so a body another session sealed always opens with
     * the key in hand. One that does not is a different vault; this session must not write
     * its items over it, and locks.
     */
    private fun openSealed(sealed: VaultParse.Sealed): VaultContents =
        sealed.openWithVaultKey(vaultKey) ?: run {
            lock()
            throw VaultReplaced()
        }

    private fun persist(
        sealed: VaultParse.Sealed,
        updated: List<VaultItem>,
        deletions: List<VaultBody.Deletion> = contents.deletions,
        // `with`, not a fresh VaultContents: the members a newer writer added and this
        // version does not understand have to survive an edit made here, or saving on an
        // older client silently destroys them.
    ) = persistContents(sealed, contents.with(updated, deletions))

    private fun persistContents(sealed: VaultParse.Sealed, next: VaultContents) {
        // Reusing the descriptor and the slots keeps the salt, the cost and every unlock
        // path exactly as they were: a save is not the moment to re-derive anything.
        commit(next) { PmVault.write(sealed.descriptor, sealed.slots, it, vaultKey) }
    }

    /**
     * Numbers [next] one past what is on disk, seals it with [seal], writes it, and remembers
     * it as what is on disk. Only under [exclusive], after which [contents] is what is on disk.
     */
    private inline fun commit(next: VaultContents, seal: (VaultContents) -> ByteArray) {
        val written = next.withGeneration(contents.generation + 1)
        val bytes = seal(written)
        store.write(bytes)
        contents = written
        seen = sha256(bytes)
        highest = written.generation
        remember()
    }

    private fun requireOpen() {
        check(!isLocked) { "this vault session was locked" }
    }

    public companion object {
        /**
         * Eight. A cap, not a judgement about how many scans an account needs: it bounds
         * what opening one item can cost, and an item with hundreds of attachments is a
         * folder wearing a password entry's clothes.
         */
        public const val MaxAttachmentsPerItem: Int = 8

        /**
         * Eight kilobytes of image, before encoding.
         *
         * Listing an item's attachments reads each one's header, so this multiplied by
         * [MaxAttachmentsPerItem] is what opening an entry costs. A thumbnail larger than
         * this is dropped rather than refused: it is a nicety, and losing it must never be
         * the reason a scan cannot be attached.
         */
        public const val MaxThumbnailSize: Int = 8 * 1024

        /**
         * How long a change waits for another writer before it fails visibly (ADR-0006). A
         * commit holds the file lock for milliseconds; ten seconds of it is a stuck process.
         */
        public const val LockTimeoutMillis: Long = 10_000

        /** How long a restore keeps the file to itself, and how long it then leaves it to others. */
        private val LongestTurn = 250.milliseconds
        private const val PauseMillis = 25L

        /**
         * The largest file an import reads, and so the largest an export writes: 2000 MiB
         * (ADR-0010 §4, R-IMPORT-02, R-EXPORT-03). Neither holds more than one attachment in
         * memory; what bounds the file is that an offset in it is an `Int`. That is four
         * hundred attachments at their maximum.
         */
        public const val MaxImportBytes: Int = 2000 * 1024 * 1024
    }
}

/** An export held in memory: the [file] to keep, and what the streamed one returns. */
public class ExportedVault(public val file: ByteArray, public val attachmentsLeftOut: Int)

/** The vault's attachments make a backup larger than a restore accepts (R-EXPORT-03). There is no backup. */
public class BackupTooLarge : IllegalStateException("the vault is too large for one backup")

/** An attachment was deleted while a backup that names it was being made. There is no backup; the next one is without it. */
public class AttachmentDeleted : IllegalStateException("an attachment was deleted while the backup was made")

/** Another window or process held the vault for longer than [VaultSession.LockTimeoutMillis]. Nothing was changed. */
public class VaultBusy : IllegalStateException("the vault is busy in another window")

/** The file on disk is a different vault now. The session has locked itself and changed nothing. */
public open class VaultReplaced(
    message: String = "the vault on disk was replaced by a different vault",
) : IllegalStateException(message)

/**
 * The file on disk is an older copy of this vault (ADR-0014 §2). The session has locked
 * itself and changed nothing; an application that handles [VaultReplaced] handles this.
 */
public class VaultRolledBack : VaultReplaced("the vault on disk was replaced by an older copy of itself")

@OptIn(ExperimentalEncodingApi::class)
private fun BlobHeader.toAttachment(id: String) = Attachment(
    id = id,
    filename = filename,
    mimeType = mimeType,
    size = size,
    createdAt = createdAt,
    // The header is JSON, so a thumbnail travels as text and is turned back into an image's
    // bytes here rather than in each platform's UI.
    thumbnail = thumbnail?.let { runCatching { Base64.decode(it) }.getOrNull() },
)
