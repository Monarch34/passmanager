package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.format.CarriedAttachment
import com.passmanager.format.PmBlob
import com.passmanager.format.VaultContents
import com.passmanager.format.VaultOpen
import com.passmanager.format.VaultParse

/**
 * Taking a vault off a device, and putting one back.
 *
 * There is no account and no server, so an export is the only way a vault ever leaves — a
 * backup, a move to a new phone, a copy kept somewhere safe. That makes it the one feature
 * whose entire purpose is to put the contents somewhere this application does not control,
 * and every decision here follows from taking that seriously.
 *
 * ### An export is a `.pmvault`
 *
 * The same magic, the same descriptor, the same wrap block, the same records — written by the
 * writer that already exists and read by the reader that already exists. A second format
 * would be a second parser to get right, a second thing to keep compatible forever, and a
 * second place for the two to disagree about what a vault is.
 *
 * The one difference is the only one that matters: **an export never carries the device's own
 * vault key.** It seals under a key drawn for that file alone, wrapped under a passphrase
 * typed at the moment of export. Wrapping the device's key for a new passphrase would make
 * every export ever taken, together with its passphrase, a permanent door into the current
 * vault — revocable only by re-encrypting everything. This way an export is a snapshot, and
 * losing one costs what was in it and nothing more.
 *
 * ### Attachments come too, and are not re-encrypted
 *
 * An export that left the scans behind would not be a copy of the vault. Each travels as a
 * whole `.pmb` file in its own record, with only the sixty bytes wrapping its key rewritten —
 * which is exactly what [PmBlob]'s decision to wrap rather than derive that key was for.
 * Moving five megabytes costs one AES block.
 *
 * ### An import is a merge, and it is shown before it is done
 *
 * Replacing the vault with the file would silently destroy whatever was added since the file
 * was made. Merging cannot, except in the one case where the file records a deletion the
 * device has not seen — which is why [ImportPreview] names the entries that would go rather
 * than counting them.
 */
internal object Transfer {

    /**
     * Reads an export far enough to say what importing it would do.
     *
     * Deliberately does not apply anything. Opening the file costs an Argon2 derivation at
     * export cost, and doing that twice — once to look and once to agree — would make the
     * preview feel like a mistake.
     */
    fun read(
        session: VaultSession,
        file: VaultParse,
        passphrase: Secret,
        now: Long,
        consented: Argon2Parameters?,
    ): ImportRead = when (file) {
        is VaultParse.Damaged -> ImportRead.Damaged(file.what, file.offset)
        is VaultParse.Unsupported -> ImportRead.Unsupported(file.container, file.schema, file.minSchema)
        VaultParse.NotAVault -> ImportRead.NotAVault
        is VaultParse.Sealed -> {
            val cost = file.descriptor.kdf
            // Before any derivation, and only from the descriptor the parser already held
            // to the format's bounds. A consent is to the cost that was shown (R-IMPORT-03).
            if (costlierThanExport(cost) && cost != consented) {
                ImportRead.NeedsConsent(cost)
            } else {
                when (val opened = file.openWithPassphrase(passphrase)) {
                    VaultOpen.Unopenable -> ImportRead.WrongPassphrase
                    is VaultOpen.Opened -> try {
                        ready(session, file, opened, now)
                    } catch (e: Throwable) {
                        // The disk stopped giving the file back: its key goes with it.
                        opened.vaultKey.destroy()
                        throw e
                    }
                }
            }
        }
    }

    /**
     * More memory or more passes than this app's own exports. Lanes are not counted: they
     * divide the memory rather than add to it, and this implementation runs them in turn.
     */
    private fun costlierThanExport(cost: Argon2Parameters): Boolean =
        cost.memoryKib > Argon2Parameters.Export.memoryKib ||
            cost.iterations > Argon2Parameters.Export.iterations

    private fun ready(
        session: VaultSession,
        parsed: VaultParse.Sealed,
        opened: VaultOpen.Opened,
        now: Long,
    ): ImportRead {
        val carried = parsed.attachments.mapNotNull { record ->
            PmBlob.identify(record.readPrefix())?.let { it.hex to record }
        }
        // The records sit outside the body's tag, so each is authentic on its own but the
        // *set* of them is not. The manifest inside the body is what binds the set, and a
        // file whose records do not match it has had one added or taken away.
        if (carried.map { it.first }.toSet() != opened.contents.attachments.toSet()) {
            opened.vaultKey.destroy()
            return ImportRead.Incomplete
        }

        // A preview of the vault as this session last saw it. Applying works the merge out
        // again under the vault's lock, against the file as it is then.
        val merged = Merge.of(session.contentsForMerge(), opened.contents, now)
        // A record can be altered without the file looking altered: only opening it says. The
        // damaged ones go no further than their count (R-IMPORT-04).
        val whole = carried.mapNotNull { (id, record) ->
            // Locked meanwhile: nobody is waiting for the answer, and applying it refuses.
            if (session.isLocked) return@mapNotNull null
            ownerIfWhole(opened.vaultKey, record.read())?.let { IncomingAttachment(id, it, record) }
        }
        val held = session.heldWhole(carried.map { it.first })
        val file = OpenedFile(opened.contents, opened.vaultKey, whole, held, now)
        merged.preview.attachmentsAdded = incoming(file, held, merged).size
        merged.preview.attachmentsDamaged = (carried.map { it.first } - whole.map { it.id }.toSet()).count { it !in held }

        return ImportRead.Ready(session, file, merged.preview)
    }

    /** The carried attachments this vault lacks and whose item survives the merge. */
    fun incoming(file: OpenedFile, here: Set<String>, merged: MergeResult): List<IncomingAttachment> =
        file.carried.filter { it.id !in here && merged.keeps(it.itemId) }
}

/** Whose an attachment is, when it is whole: its details and its content both open under [key]. */
internal fun ownerIfWhole(key: Secret, record: ByteArray): ItemId? =
    PmBlob.readHeader(key, record)?.itemId?.takeIf { PmBlob.readContent(key, record)?.use { true } ?: false }

/** A whole attachment of the file's, still in the file, and the item it belongs to. */
internal class IncomingAttachment(val id: String, val itemId: ItemId, val record: CarriedAttachment)

/**
 * An export, opened: what it holds, the key its attachments are sealed under, and the clock
 * its timestamps are clamped against. Kept until the import is applied or discarded.
 */
internal class OpenedFile(
    val contents: VaultContents,
    val key: Secret,
    /** The whole attachments of the file. */
    val carried: List<IncomingAttachment>,
    /** Which of the file's attachments the vault held whole when the file was read. */
    val held: Set<String>,
    val now: Long,
)

/** How reading an export turned out. Mirrors the container's outcomes rather than flattening them. */
public sealed interface ImportRead {

    /**
     * The file opened and can be applied. Holds the file's vault key until [apply] or
     * [discard], because the attachments cannot be moved without it.
     */
    public class Ready internal constructor(
        private val session: VaultSession,
        private val file: OpenedFile,
        public val preview: ImportPreview,
    ) : ImportRead {

        private var spent = false

        /** Performs the merge: the vault is written once, or not at all, and then its attachments. */
        public fun apply(): Unit = apply(afterEntries = {})

        /** The same, saying when the entries are in the vault: the attachments can take minutes more. */
        public fun apply(afterEntries: () -> Unit) {
            check(!spent) { "this import was already applied or discarded" }
            spent = true
            try {
                session.applyImport(file, afterEntries)
            } finally {
                file.key.destroy()
            }
        }

        /** Changes nothing, and lets go of the file's key. */
        public fun discard() {
            spent = true
            file.key.destroy()
        }
    }

    /**
     * The passphrase was wrong, or the file was edited. One outcome, as everywhere else:
     * saying which would tell an attacker whether their forgery was structurally sound.
     */
    public data object WrongPassphrase : ImportRead

    /** Provably broken, proved without a key. */
    public class Damaged(public val what: String, public val offset: Int) : ImportRead

    /** Written by a version this build cannot read. */
    public class Unsupported(public val container: Int, public val schema: Int, public val minSchema: Int) : ImportRead

    public data object NotAVault : ImportRead

    /**
     * The file opened, and the attachments it carries are not the ones it says it carries.
     *
     * Refused rather than imported in part. Everything in it is authentic — but something has
     * been removed from it since it was written, and importing "most of" a backup quietly is
     * how someone finds out years later that a scan they were relying on is not there.
     */
    public data object Incomplete : ImportRead

    /**
     * The file asks for a costlier derivation than this app's own exports
     * ([Argon2Parameters.Export]), and nothing was derived (R-IMPORT-03).
     *
     * A file made elsewhere may ask for up to the format's ceiling, minutes of work on a
     * phone, before it can say whether the passphrase was right. The owner is shown [cost]
     * and asked; [VaultSession.readWithConsent] with that cost then derives. Asking rather
     * than refusing, because a later version with stronger defaults writes such files too.
     */
    public class NeedsConsent(public val cost: Argon2Parameters) : ImportRead
}
