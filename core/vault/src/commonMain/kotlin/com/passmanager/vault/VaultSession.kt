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
 * An open vault. It holds the vault key until [lock] destroys it.
 *
 * Another session may write the same file, so every change is made to what is on disk, with both
 * locks held (ADR-0006).
 *
 * Every write numbers the body one past the one it read. A file with a lower number than this
 * session has seen is an older copy put back, and the session locks ([VaultRolledBack]): saving over
 * it could seal new items under an old passphrase (ADR-0014 §2).
 */
@OptIn(ExperimentalEncodingApi::class)
public class VaultSession internal constructor(
    private val store: VaultFileStore,
    private val blobs: BlobFileStore,
    private val vaultKey: Secret,
    private var contents: VaultContents,
    /** SHA-256 of the bytes this session last read or wrote; a mismatch means someone else wrote. */
    private var seen: ByteArray,
    /** Null when the application keeps no such record. */
    private val freshness: FreshnessRecord? = null,
    /** Puts the copy this session was opened from in the main file's place; null when that opened. */
    private var repair: (() -> Unit)? = null,
) {

    /** The vault's file was damaged or gone, and this is its copy. The owner is told (R-VAULT-19). */
    public val openedFromCopy: Boolean = repair != null

    private val guard = newThreadLock()

    internal val vaultId: String = Vault.idOf(vaultKey)

    /** The highest generation read or written here. */
    private var highest: Long = contents.generation

    internal val generationOnOpen: Long = contents.generation

    /**
     * False for an older copy (ADR-0014 §4) and for the second copy, which can be one save behind: an item
     * they call deleted may have come back since.
     */
    private var sweeps: Boolean = repair == null

    /**
     * What [lock] erases besides [contents]: what was replaced or deleted, and what could not be saved. Not
     * sooner: a screen may still draw it, or try again.
     */
    private val leftBehind = ArrayList<VaultItem>()

    /** The item of each attachment whose header has been read. It never changes for an id. */
    private val owners = HashMap<String, ItemId>()

    @Volatile
    public var isLocked: Boolean = false
        private set

    public val items: List<VaultItem> get() = guard.withLock { contents.items }

    public val deletions: List<VaultBody.Deletion> get() = guard.withLock { contents.deletions }

    /** Reloads if another session has written the file; returns whether it did. */
    public fun refresh(): Boolean = guard.withLock {
        requireOpen()
        if (repair != null) return false
        // No file lock: a store replaces the file whole, so a read sees one version or the other.
        val bytes = store.read()
        val hash = sha256(bytes)
        if (hash.contentEquals(seen)) return false
        replaceContents(openFromDisk(bytes))
        seen = hash
        true
    }

    /** Inserts or replaces by id. */
    public fun save(item: VaultItem) {
        eraseWithLock(listOf(item))
        save { listOf(item) }
    }

    /** For entries that may never get into the vault: [lock] erases their secrets too, or this does if it came first. */
    public fun eraseWithLock(items: List<VaultItem>): Unit = guard.withLock {
        if (isLocked) items.forEach(::erase) else leftBehind += items
    }

    private fun erase(item: VaultItem) = item.payload.secretFields().forEach { it.destroy() }

    /**
     * [change] gets the entries as they are on disk and returns those to insert or replace. All of
     * them are written, or none.
     */
    public fun save(change: (List<VaultItem>) -> List<VaultItem>): Unit = exclusive { sealed ->
        val saved = change(contents.items).also(::eraseWithLock).associateBy { it.id }
        val known = contents.items.mapTo(HashSet()) { it.id }
        val updated = contents.items.map { saved[it.id] ?: it } + saved.values.filter { it.id !in known }
        // An import can bring a deleted id back; its tombstone must go, or the next merge removes it.
        persist(sealed, updated, contents.deletions.filterNot { it.id in saved })
    }

    /** Also records the deletion at [now]: otherwise importing an older file brings the item back. */
    public fun delete(id: ItemId, now: Long): Unit = exclusive { sealed ->
        val doomed = attachments(id)
        // The vault first: a crash in between leaves orphans for the next sweep. The other order could
        // lose the attachments of an item that is still there.
        persist(
            sealed,
            contents.items.filterNot { it.id == id },
            // At most one tombstone per id.
            contents.deletions.filterNot { it.id == id } + VaultBody.Deletion(id, now),
        )
        for (attachment in doomed) blobs.delete(attachment.id)
    }

    /** Every field but a card's security code, which would match inside most card numbers. */
    public fun search(query: String): List<VaultItem> = guard.withLock {
        requireOpen()
        val needle = query.trim().foldForSearch()
        if (needle.isEmpty()) return contents.items
        contents.items.filter { it.matchesSearch(needle) }
    }

    /** Only an attachment says whose it is; that is remembered in [owners] (R-ATTACH-09). */
    public fun attachments(itemId: ItemId): List<Attachment> = guard.withLock {
        requireOpen()
        blobs.list().mapNotNull { id ->
            if (ownerOf(id) == itemId) headerOf(id)?.toAttachment(id) else null
        }.sortedBy { it.createdAt }
    }

    /** Does not write the vault. A [thumbnail] over [MaxThumbnailSize] is dropped. */
    public fun attach(
        itemId: ItemId,
        filename: String,
        mimeType: String,
        content: Secret,
        createdAt: Long,
        thumbnail: ByteArray? = null,
    ): Attachment = exclusive {
        // Checked against the disk: another window may have deleted the item.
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
            thumbnail = thumbnail
                ?.takeIf { it.isNotEmpty() && it.size <= MaxThumbnailSize }
                ?.let { Base64.encode(it) },
        )
        blobs.write(id.hex, PmBlob.create(vaultKey, id, header, content))
        header.toAttachment(id.hex)
    }

    /** The caller owns the result and must destroy it. */
    public fun openAttachment(id: String): Secret? = guard.withLock {
        requireOpen()
        val bytes = recordOf(id) ?: return null
        PmBlob.readContent(vaultKey, bytes)
    }

    public fun deleteAttachment(id: String): Unit = exclusive {
        blobs.delete(id)
    }

    /**
     * Removes the attachments of deleted items. Those of an item the vault has never heard of stay: it may
     * be an older copy, and the newer file may come back (R-VAULT-16).
     */
    public fun sweepOrphanedAttachments(): Unit = exclusive { sweepUnderLock() }

    /**
     * How many attachments no entry can show, because their own details do not open: they are damaged,
     * or of another vault. One the disk did not give is not counted: it may be whole.
     */
    public fun unreadableAttachments(): Int = blobs.list().count { id ->
        // One attachment per turn of the lock: locking must not wait for all of them.
        guard.withLock {
            requireOpen()
            isUnreadable(id)
        }
    }

    /** Returns how many are still there, because the disk did not let go of them. */
    public fun removeUnreadableAttachments(): Int = exclusive {
        val unreadable = blobs.list().filter(::isUnreadable)
        unreadable.forEach(blobs::delete)
        unreadable.intersect(blobs.list().toSet()).size
    }

    private fun isUnreadable(id: String): Boolean =
        prefixOf(id)?.let { PmBlob.readHeader(vaultKey, it) == null } ?: false

    private fun sweepUnderLock() {
        blobs.sweepUnfinished()
        if (!sweeps) return
        val gone = contents.deletions.mapTo(HashSet()) { it.id } - contents.items.mapTo(HashSet()) { it.id }
        for (id in blobs.list()) if (ownerOf(id) in gone) blobs.delete(id)
    }

    private fun ownerOf(id: String): ItemId? =
        owners[id] ?: headerOf(id)?.itemId?.also { owners[id] = it }

    private fun headerOf(id: String): BlobHeader? = prefixOf(id)?.let { PmBlob.readHeader(vaultKey, it) }

    /** Null when it cannot be read. */
    private fun prefixOf(id: String): ByteArray? =
        runCatching { blobs.readPrefix(id, PmBlob.HeaderPrefixSize) }.getOrNull()

    /** The whole file, sealed; null when it cannot be read. */
    private fun recordOf(id: String): ByteArray? = runCatching { blobs.read(id) }.getOrNull()

    /**
     * A damaged attachment does not count as held, so that an import replaces it (R-IMPORT-05).
     *
     * Empty once the session is locked, not an exception: applying the import refuses then anyway.
     */
    internal fun heldWhole(ids: List<String>): Set<String> = ids.filterTo(HashSet()) { id ->
        guard.withLock { !isLocked && recordOf(id)?.let { ownerIfWhole(vaultKey, it) } != null }
    }

    /**
     * The whole vault as one file under [passphrase], sealed with a key drawn for this file alone.
     *
     * It goes to [out] a piece at a time, since a vault's scans can be larger than memory. When this
     * throws, what [out] was given is not a backup.
     *
     * The items and the list of attachments are taken under the vault's locks; the derivation runs
     * holding neither. [passphrase] is held to [PassphrasePolicy.MinLength] (ADR-0012). [maxBytes] is
     * what a restore accepts (R-EXPORT-03).
     *
     * @return how many attachments were left out because they are damaged on this device. The owner must
     *   be told: nothing in the file shows it (R-EXPORT-01).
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
            exclusive { contents to toExport() }
        } catch (e: Exception) {
            // The vault's file cannot be repaired: back up what was opened from the copy.
            if (repair == null || isLocked) throw e
            guard.withLock {
                requireOpen()
                contents to toExport()
            }
        }

        var size = 0L
        fun count(bytes: Int) {
            size += bytes
            if (size > maxBytes) throw BackupTooLarge()
        }
        var leftOut = 0
        PmVault.export(
            // An export has its own key, and no generation (ADR-0014 §1).
            snapshot.withGeneration(0),
            passphrase,
            parameters,
            carried = {
                // One attachment per turn of the lock: locking must not wait for the whole backup.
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

    /** Not those of an entry this vault does not have: the owner could not see what fills the backup. */
    private fun toExport(): List<String> {
        val here = contents.items.mapTo(HashSet()) { it.id }
        return blobs.list().filter { id -> ownerOf(id).let { it == null || it in here } }
    }

    /** The same, held in memory whole. */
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
     * Replaces the passphrase; the vault key stays, so every other way in keeps working. Returns false,
     * and changes nothing, when [current] does not open the vault.
     *
     * [current] is asked for even though the vault is open: an unlocked phone left on a desk must not be
     * enough to lock its owner out.
     *
     * Both derivations run without a lock; what is on disk afterwards is then sealed under both
     * (ADR-0006 §2). Only [next] is held to [PassphrasePolicy.MinLength]: an older vault may have a
     * shorter one (ADR-0012).
     */
    @Throws(PassphraseTooShort::class)
    public fun changePassphrase(
        current: Secret,
        next: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Default,
    ): Boolean {
        requireOpen()
        PassphrasePolicy.require(next)
        // The passphrase is tried on the file, so a damaged one is repaired first.
        if (repair != null) exclusive { }
        val sealed = PmVault.parse(store.read()) as? VaultParse.Sealed
            ?: error("the vault on disk is no longer readable")
        when (val opened = sealed.openWithPassphrase(current)) {
            VaultOpen.Unopenable -> return false
            // A second copy of the key and the entries this session already holds.
            is VaultOpen.Opened -> {
                opened.vaultKey.destroy()
                opened.contents.items.forEach(::erase)
            }
        }
        val prepared = PmVault.deriveRekey(next, parameters)
        try {
            exclusive { commit(contents) { prepared.seal(it, vaultKey) } }
        } finally {
            prepared.destroy()
        }
        return true
    }

    /** Says what importing [file] would do, and does none of it. Its times are clamped to [now]. */
    public fun read(file: ByteArray, passphrase: Secret, now: Long): ImportRead {
        requireOpen()
        return Transfer.read(this, PmVault.parse(file), passphrase, now, consented = null)
    }

    /**
     * For a file on disk: at most one of its attachments is in memory at a time. [source] is read again
     * when the import is applied, and must stay readable until then.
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
     * Merges again rather than using the preview: another session may have saved since.
     *
     * The vault is written first: a crash then leaves orphans for the next sweep, not items without
     * their attachments. The wrapped keys are made under the lock, all of them, and the files are
     * written after it, so that locking or changing the vault does not wait for gigabytes (R-IMPORT-08).
     * [afterEntries] runs between the two.
     */
    internal fun applyImport(file: OpenedFile, afterEntries: () -> Unit) {
        val (salt, moving) = exclusive { sealed ->
            val merged = Merge.of(contents, file.contents, file.now)
            // What was whole at the preview and is still there; opening them all again would hold the lock.
            val incoming = Transfer.incoming(file, file.held intersect blobs.list().toSet(), merged)
            persistContents(sealed, merged.contents)
            // An imported tombstone may have removed an item whose attachments are now orphans.
            sweepUnderLock()
            sealed.descriptor.salt to incoming.mapNotNull { attachment ->
                PmBlob.rewrap(file.key, vaultKey, attachment.record.readPrefix())?.let { attachment to it }
            }
        }
        afterEntries()
        var sincePause = TimeSource.Monotonic.markNow()
        for ((attachment, prefix) in moving) {
            // A waiter polls for the file, and would hardly ever find it free between two attachments.
            if (sincePause.elapsedNow() > LongestTurn) {
                pauseThread(PauseMillis)
                sincePause = TimeSource.Monotonic.markNow()
            }
            val record = attachment.record.read()
            prefix.copyInto(record)
            try {
                fileLocked {
                    // Another salt means another vault, or a new passphrase. The first could not open what is
                    // wrapped here; after the second, the backup has to be restored again for the rest.
                    val here = PmVault.parse(store.read()) as? VaultParse.Sealed
                    check(here?.descriptor?.salt.contentEquals(salt)) { "the vault was replaced while the backup was restored" }
                    blobs.write(attachment.id, record)
                }
            } catch (busy: VaultBusy) {
                // VaultBusy promises that nothing was written. By now something was.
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
            // The session is locked for it, and the application has to hear why.
            throw replaced
        } catch (_: IllegalStateException) {
            // Locked meanwhile, or busy: the next unlock sweeps them up.
        }
    }

    /** For registering another way in. The key is lent for the call: [block] must not keep it. */
    public fun <R> useVaultKey(block: (Secret) -> R): R = guard.withLock {
        requireOpen()
        block(vaultKey)
    }

    /**
     * Destroys the key; the session cannot be used afterwards.
     *
     * Waits for a change in progress, which would otherwise seal with a half-wiped key. A passphrase
     * change or export still deriving finds the session locked and commits nothing (ADR-0006 §3).
     */
    public fun lock(): Unit = guard.withLock {
        if (!isLocked) {
            vaultKey.destroy()
            // An item kept past the lock has destroyed secrets, not readable ones (ADR-0013 §3).
            contents.items.forEach(::erase)
            leftBehind.forEach(::erase)
            leftBehind.clear()
            contents = VaultContents()
            owners.clear()
            isLocked = true
        }
    }

    /** Runs [block] under both locks, the in-process one first, with [contents] as they are on disk. */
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

    /** Call under the file's lock, before anything reads the file. */
    private fun mend() {
        repair?.invoke()
        repair = null
    }

    private fun catchUp(): VaultParse.Sealed {
        val bytes = store.read()
        val sealed = PmVault.parse(bytes) as? VaultParse.Sealed
            ?: error("the vault on disk is no longer readable")
        val hash = sha256(bytes)
        if (!hash.contentEquals(seen)) {
            replaceContents(openSealed(sealed))
            seen = hash
        }
        return sealed
    }

    /** Locks the session and throws if [next] is older than what it has seen (ADR-0014 §2). */
    private fun replaceContents(next: VaultContents) {
        if (next.generation < highest) {
            next.items.forEach(::erase)
            lock()
            throw VaultRolledBack()
        }
        highest = next.generation
        remember()
        leftBehind += contents.items
        contents = next
    }

    /** Runs after the write, so it must never fail the save. */
    internal fun remember() {
        val record = freshness ?: return
        record.record(vaultId, highest)
    }

    /** The owner chose this older copy (ADR-0014 §3). */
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

    /** A vault's key never changes, so a body it does not open is another vault, not to be written over. */
    private fun openSealed(sealed: VaultParse.Sealed): VaultContents =
        sealed.openWithVaultKey(vaultKey) ?: run {
            lock()
            throw VaultReplaced()
        }

    private fun persist(
        sealed: VaultParse.Sealed,
        updated: List<VaultItem>,
        deletions: List<VaultBody.Deletion> = contents.deletions,
        // `with`, not a fresh VaultContents: a newer writer's members have to survive.
    ) = persistContents(sealed, contents.with(updated, deletions))

    private fun persistContents(sealed: VaultParse.Sealed, next: VaultContents) {
        commit(next) { PmVault.write(sealed.descriptor, sealed.slots, it, vaultKey) }
    }

    /** Only under [exclusive]: [contents] has to be what is on disk. */
    private inline fun commit(next: VaultContents, seal: (VaultContents) -> ByteArray) {
        val written = next.withGeneration(contents.generation + 1)
        val bytes = seal(written)
        store.write(bytes)
        val kept = written.items.associateBy { it.id }
        leftBehind += contents.items.filter { kept[it.id] !== it }
        contents = written
        seen = sha256(bytes)
        highest = written.generation
        remember()
    }

    private fun requireOpen() {
        check(!isLocked) { "this vault session was locked" }
    }

    public companion object {
        /** Bounds what opening one item costs. */
        public const val MaxAttachmentsPerItem: Int = 8

        /** In bytes, before encoding. Every attachment's header is read to list an item. */
        public const val MaxThumbnailSize: Int = 8 * 1024

        /** A commit holds the file lock for milliseconds; ten seconds of it is a stuck process. */
        public const val LockTimeoutMillis: Long = 10_000

        /** How long a restore keeps the file to itself, and how long it then leaves it to others. */
        private val LongestTurn = 250.milliseconds
        private const val PauseMillis = 25L

        /** For an export too. An offset in the file is an `Int` (ADR-0010 §4, R-IMPORT-02, R-EXPORT-03). */
        public const val MaxImportBytes: Int = 2000 * 1024 * 1024
    }
}

public class ExportedVault(public val file: ByteArray, public val attachmentsLeftOut: Int)

/** A restore would not accept the backup (R-EXPORT-03). There is no backup. */
public class BackupTooLarge : IllegalStateException("the vault is too large for one backup")

/** Deleted while a backup that names it was being made. There is no backup. */
public class AttachmentDeleted : IllegalStateException("an attachment was deleted while the backup was made")

/** Held for longer than [VaultSession.LockTimeoutMillis]. Nothing was changed. */
public class VaultBusy : IllegalStateException("the vault is busy in another window")

/** The session has locked itself and changed nothing. */
public open class VaultReplaced(
    message: String = "the vault on disk was replaced by a different vault",
) : IllegalStateException(message)

/** An older copy of this vault (ADR-0014 §2). The session has locked itself and changed nothing. */
public class VaultRolledBack : VaultReplaced("the vault on disk was replaced by an older copy of itself")

@OptIn(ExperimentalEncodingApi::class)
private fun BlobHeader.toAttachment(id: String) = Attachment(
    id = id,
    filename = filename,
    mimeType = mimeType,
    size = size,
    createdAt = createdAt,
    thumbnail = thumbnail?.let { runCatching { Base64.decode(it) }.getOrNull() },
)
