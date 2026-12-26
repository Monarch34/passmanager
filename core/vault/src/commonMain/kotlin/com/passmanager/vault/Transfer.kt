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
 * Reading an export for import. An import is a merge, shown as an [ImportPreview] before it is done.
 */
internal object Transfer {

    /** Applies nothing. The opened file is kept, so that agreeing costs no second derivation. */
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
            // Before any derivation. A consent holds only for the cost that was shown (R-IMPORT-03).
            if (costlierThanExport(cost) && cost != consented) {
                ImportRead.NeedsConsent(cost)
            } else {
                when (val opened = file.openWithPassphrase(passphrase)) {
                    VaultOpen.Unopenable -> ImportRead.WrongPassphrase
                    is VaultOpen.Opened -> try {
                        ready(session, file, opened, now)
                    } catch (e: Throwable) {
                        // The file could not be read to its end: its key goes with it.
                        opened.vaultKey.destroy()
                        throw e
                    }
                }
            }
        }
    }

    /** Lanes do not count: they divide the memory, and run in turn here. */
    private fun costlierThanExport(cost: Argon2Parameters): Boolean =
        cost.memoryKib > Argon2Parameters.Export.memoryKib ||
            cost.iterations > Argon2Parameters.Export.iterations

    private fun ready(
        session: VaultSession,
        parsed: VaultParse.Sealed,
        opened: VaultOpen.Opened,
        now: Long,
    ): ImportRead {
        // Whatever becomes of the import.
        session.eraseWithLock(opened.contents.items)
        val carried = parsed.attachments.mapNotNull { record ->
            PmBlob.identify(record.readPrefix())?.let { it.hex to record }
        }
        // The records are outside the body's tag: only the manifest shows one added or taken away.
        if (carried.map { it.first }.toSet() != opened.contents.attachments.toSet()) {
            opened.vaultKey.destroy()
            return ImportRead.Incomplete
        }

        // Only a preview: applying merges again, under the lock, with the file as it is then.
        val merged = Merge.of(session.contentsForMerge(), opened.contents, now)
        // Damage inside a record shows only on opening it (R-IMPORT-04).
        val whole = carried.mapNotNull { (id, record) ->
            // Locked meanwhile: nobody waits for the answer, and applying it refuses.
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

/** The owner of an attachment that is whole, details and content both; null otherwise. */
internal fun ownerIfWhole(key: Secret, record: ByteArray): ItemId? =
    PmBlob.readHeader(key, record)?.itemId?.takeIf { PmBlob.readContent(key, record)?.use { true } ?: false }

/** Whole, and still in the file. */
internal class IncomingAttachment(val id: String, val itemId: ItemId, val record: CarriedAttachment)

/** An opened export. Its [key] lives until the import is applied or discarded. */
internal class OpenedFile(
    val contents: VaultContents,
    val key: Secret,
    val carried: List<IncomingAttachment>,
    /** Which of the file's attachments the vault held whole when the file was read. */
    val held: Set<String>,
    val now: Long,
)

public sealed interface ImportRead {

    /** Holds the file's vault key until [apply] or [discard]: one of them must be called. */
    public class Ready internal constructor(
        private val session: VaultSession,
        private val file: OpenedFile,
        public val preview: ImportPreview,
    ) : ImportRead {

        private var spent = false

        /** Writes the vault once or not at all, and then its attachments. */
        public fun apply(): Unit = apply(afterEntries = {})

        /** [afterEntries] runs once the entries are in; the attachments can take minutes more. */
        public fun apply(afterEntries: () -> Unit) {
            check(!spent) { "this import was already applied or discarded" }
            spent = true
            try {
                session.applyImport(file, afterEntries)
            } finally {
                file.key.destroy()
            }
        }

        /** Changes nothing, and destroys the file's key. */
        public fun discard() {
            spent = true
            file.key.destroy()
        }
    }

    /** A wrong passphrase or an edited file: they cannot be told apart. */
    public data object WrongPassphrase : ImportRead

    /** Provably broken, without a key. */
    public class Damaged(public val what: String, public val offset: Int) : ImportRead

    /** Written by a version this build cannot read. */
    public class Unsupported(public val container: Int, public val schema: Int, public val minSchema: Int) : ImportRead

    public data object NotAVault : ImportRead

    /**
     * Its attachments are not the ones it says it carries: something was removed or added. Refused
     * whole, so that no one relies on a backup that quietly lost a scan.
     */
    public data object Incomplete : ImportRead

    /**
     * The file asks for a costlier derivation than [Argon2Parameters.Export], and nothing was derived
     * (R-IMPORT-03). Show the owner [cost], then call [VaultSession.readWithConsent] with it.
     */
    public class NeedsConsent(public val cost: Argon2Parameters) : ImportRead
}
