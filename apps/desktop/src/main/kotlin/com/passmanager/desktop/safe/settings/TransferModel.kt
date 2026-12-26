package com.passmanager.desktop.safe.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.design.readableSize
import com.passmanager.desktop.safe.data.ChosenFiles
import com.passmanager.desktop.safe.data.TransferFile
import com.passmanager.desktop.safe.data.copyAtMost
import com.passmanager.desktop.safe.session.Refusal
import com.passmanager.desktop.safe.session.VaultAccess
import com.passmanager.format.PmVault
import com.passmanager.format.VaultParse
import com.passmanager.vault.AttachmentDeleted
import com.passmanager.vault.BackupTooLarge
import com.passmanager.vault.ImportPreview
import com.passmanager.vault.ImportRead
import com.passmanager.vault.VaultSession
import java.io.File
import java.io.IOException

/**
 * Export and import: taking the safe off this computer, and putting a backup back.
 *
 * What it holds between two clicks — an export, a previewed import with the file's key — is vault
 * contents held outside the vault, so it is let go of the moment the safe locks. The files
 * themselves are [TransferFile]s in [folder].
 */
class TransferModel(
    private val access: VaultAccess,
    private val exportKdf: Argon2Parameters,
    /** The application's own. */
    private val folder: File,
    /** The largest file an import reads (R-IMPORT-02); tests pass a small one. */
    private val maxImportBytes: Int,
    private val chosen: ChosenFiles,
    private val onImported: () -> Unit,
) {
    private val sessions = access.sessions
    private val outcome = access.outcome

    /** Set while a key is being derived, here or by another feature, or a backup is being restored. */
    val busy: Boolean get() = access.deriving || restoring

    var restoring by mutableStateOf(false)
        private set

    /** An export, waiting for the owner to choose where it goes. */
    var pendingExport by mutableStateOf<PendingExport?>(null)
        private set

    /** A backup that was chosen, while its passphrase is asked for. */
    private var picked by mutableStateOf<TransferFile?>(null)

    val asksPassphrase: Boolean get() = picked != null

    /** What was wrong with the passphrase typed last, for the question that asks for it again (R-FLOW-20). */
    var passphraseProblem by mutableStateOf<String?>(null)
        private set

    /** What the chosen file is called, for the question about its passphrase. */
    var pickedName = ""
        private set

    /** An import that has been read and previewed, waiting to be agreed to or refused. */
    private var pendingImport by mutableStateOf<FileRead?>(null)

    val importPreview: ImportPreview? get() = pendingImport?.ready?.preview

    /**
     * The cost an import file asks for when it is costlier than this app's exports, while the
     * owner decides whether to spend it (R-IMPORT-03). Null when nothing is being asked.
     */
    val askedCost: Argon2Parameters? get() = asked?.cost

    /** The file and passphrase [askedCost] is about; let go of with the answer or the lock. */
    private var asked by mutableStateOf<Outcome.Asked?>(null)

    init {
        sessions.onLocked {
            discardImport()
            refuseCost()
            discardExport()
        }
    }

    fun export(passphrase: String) {
        val open = sessions.session ?: return
        access.derive(
            failed = "The backup couldn't be made. Check that the disk has free space, then try again.",
            work = {
                holding { file ->
                    val leftOut = try {
                        Secret.ofUtf8(passphrase).use { open.export(it, exportKdf, maxImportBytes, file::write) }
                    } catch (_: AttachmentDeleted) {
                        throw Refusal("An attachment was deleted while the backup was being made. Make the backup again.")
                    } catch (_: BackupTooLarge) {
                        throw Refusal(
                            "This safe's attachments are too large for one backup. A backup may be " +
                                "${readableSize(maxImportBytes.toLong())}. Delete the ones you don't need, then try again.",
                        )
                    }
                    PendingExport(file, leftOut)
                }
            },
            dropped = { it.file.close() },
            done = { pendingExport = it },
        )
    }

    /** What [work] makes of a new file, which is let go of if it fails. */
    private inline fun <T> holding(work: (TransferFile) -> T): T {
        val file = TransferFile(folder)
        try {
            return work(file)
        } catch (e: Throwable) {
            file.close()
            throw e
        }
    }

    /**
     * Writes the export where the owner chose, and forgets it either way. One that is short of an
     * attachment says so (R-EXPORT-01): the file is whole and never will itself.
     */
    fun writeExport(destination: File) {
        val export = pendingExport ?: return
        pendingExport = null
        access.write(
            failed = "The backup couldn't be saved. Choose another place.",
            work = {
                export.file.use { chosen.write(destination, it::copyTo) }
                // Thrown so that it is said even on the lock screen: the backup is there by now.
                when (val leftOut = export.attachmentsLeftOut) {
                    0 -> Unit
                    1 -> throw Refusal("Exported to ${destination.name}, without 1 damaged attachment that can't be read.")
                    else -> throw Refusal(
                        "Exported to ${destination.name}, without $leftOut damaged attachments that can't be read.",
                    )
                }
            },
        ) { outcome.tell("Exported to ${destination.name}.") }
    }

    /**
     * Drops an export the owner gave up. It is the whole vault, sealed but decryptable by whoever
     * knows the passphrase they just typed; there is no reason to keep it.
     */
    fun discardExport() {
        pendingExport?.file?.close()
        pendingExport = null
    }

    /**
     * Takes in the file the owner chose, to ask for its passphrase next. What is wrong with it
     * whatever the passphrase is, is said now: under a passphrase, it reads as if that were wrong
     * (R-IMPORT-12). One over [maxImportBytes] is refused before it is read (R-IMPORT-02).
     */
    fun pickImport(from: File) {
        val open = sessions.session ?: return
        if (busy) return
        // Another file: what was asked or shown about the one before is over, and its keys go.
        refuseCost()
        discardImport()
        pickedName = from.name
        access.derive(
            failed = Unreadable,
            work = {
                holding { file ->
                    copy(from, file, whileOpen = open)
                    unusable(PmVault.parse(file))?.let { throw Refusal(it) }
                    file
                }
            },
            dropped = TransferFile::close,
            done = { picked = it },
        )
    }

    /** Opens the chosen file and previews what restoring it would do. A mistyped passphrase leaves it for the next. */
    fun readImport(passphrase: String) {
        val open = sessions.session ?: return
        val file = picked ?: return
        passphraseProblem = null
        access.derive(
            failed = Unreadable,
            work = {
                val secret = Secret.ofUtf8(passphrase)
                try {
                    val read = open.read(file, secret, access.clock())
                    if (read is ImportRead.NeedsConsent) {
                        Outcome.Asked(read.cost, file, secret)
                    } else {
                        secret.destroy()
                        Outcome.Read(FileRead(read, file))
                    }
                } catch (e: Throwable) {
                    secret.destroy()
                    file.close()
                    throw e
                }
            },
            dropped = { result ->
                when (result) {
                    is Outcome.Asked -> result.letGo()
                    is Outcome.Read -> result.import.letGo()
                }
            },
            settled = { picked = null },
            done = { result ->
                when (result) {
                    is Outcome.Asked -> asked = result
                    is Outcome.Read -> preview(result.import)
                }
            },
        )
    }

    /** A copy, so that what is applied is what was previewed, whatever becomes of [from] in between. */
    private fun copy(from: File, to: TransferFile, whileOpen: VaultSession) {
        try {
            val all = from.length() <= maxImportBytes && from.inputStream().use {
                it.copyAtMost(maxImportBytes) { bytes, count ->
                    // Or the safe could not be opened again before the copy nobody waits for was over.
                    if (whileOpen.isLocked) throw IOException("the safe was locked")
                    to.write(bytes, count)
                }
            }
            if (all) return
        } catch (_: TransferFile.NoRoom) {
            throw Refusal("The disk doesn't have enough free space to open this backup.")
        }
        throw Refusal("This file is larger than the ${readableSize(maxImportBytes.toLong())} a backup may be.")
    }

    /** The owner agreed to [askedCost]: derive at exactly that cost, then preview. */
    fun agreeToCost() {
        val open = sessions.session ?: return
        val agreed = asked ?: return
        // The passphrase is erased by the work it is handed to, so it is handed over only when that runs.
        if (busy) return
        asked = null
        access.derive(
            failed = Unreadable,
            work = {
                try {
                    val read = agreed.passphrase.use { open.readWithConsent(agreed.file, it, access.clock(), agreed.cost) }
                    FileRead(read, agreed.file)
                } catch (e: Throwable) {
                    agreed.file.close()
                    throw e
                }
            },
            dropped = FileRead::letGo,
            done = ::preview,
        )
    }

    /** The owner declined, or the safe locked: nothing is derived and the passphrase goes. */
    fun refuseCost() {
        asked?.letGo()
        asked = null
    }

    private fun preview(import: FileRead) {
        val read = import.read
        if (read !is ImportRead.Ready && read != ImportRead.WrongPassphrase) import.letGo()
        when (read) {
            is ImportRead.Ready -> pendingImport = import
            // An edited file gets the same answer, for the same reason as an unlock.
            ImportRead.WrongPassphrase -> {
                picked = import.file
                passphraseProblem = "That passphrase doesn't open this file."
            }
            ImportRead.Incomplete -> outcome.refuse(
                "This file is missing attachments it says it carries, so restoring it would quietly " +
                    "lose them. Use an unaltered copy.",
            )
            // pickImport let none of the first three through, and agreeToCost asks for no other cost
            // than the one shown; said rather than ignored all the same.
            is ImportRead.Damaged, is ImportRead.Unsupported, ImportRead.NotAVault, is ImportRead.NeedsConsent ->
                outcome.refuse(Unreadable)
        }
    }

    /**
     * Merges the previewed backup into the safe. Derives nothing and takes no turn, so the safe can
     * be locked and opened, and entries saved, while the attachments are still being written;
     * closing the window waits for them (R-IMPORT-08).
     */
    fun applyImport() {
        val import = pendingImport ?: return
        // Kept for the next click rather than dropped while other work is under way.
        if (busy) return
        pendingImport = null
        // One that changes nothing here still leaves which entries it knows to be deleted, so that an
        // older backup doesn't bring them back. That is no restore, and nothing is said of it.
        val restores = import.ready?.preview?.isEmpty == false
        restoring = restores
        access.write(
            failed = "The backup couldn't be restored in full. Check that the disk has free space, then restore it again.",
            work = {
                try {
                    chosen.seenThrough { restore(import) }
                } finally {
                    import.letGo()
                }
            },
            settled = {
                restoring = false
                onImported()
            },
        ) {
            if (restores) outcome.tell("Backup restored.")
        }
    }

    private fun restore(import: FileRead) {
        unfinished.createNewFile()
        var missing = false
        try {
            import.ready?.apply {
                missing = true
                access.onScreen(onImported)
            }
            missing = false
        } finally {
            if (!missing) unfinished.delete()
        }
    }

    /** There while attachments are missing: a restore is writing them, or one ended before they were all in. */
    private val unfinished = File(folder, "restore.unfinished")

    /** Says once that the last restore ended before every attachment was in (R-IMPORT-10). */
    fun sayIfCutOff() {
        if (!restoring && unfinished.delete()) {
            outcome.refuse(
                "The last restore was cut off, so some attachments may be missing. " +
                    "Restore the same backup again to add them.",
            )
        }
    }

    /** The owner gave the import up, or the safe locked. */
    fun discardImport() {
        picked?.close()
        picked = null
        passphraseProblem = null
        pendingImport?.letGo()
        pendingImport = null
    }

    /** What trying a passphrase came to: the file asks for a costlier unlock first, or it was read. */
    private sealed interface Outcome {
        class Asked(val cost: Argon2Parameters, val file: TransferFile, val passphrase: Secret) : Outcome {
            fun letGo() {
                passphrase.destroy()
                file.close()
            }
        }
        class Read(val import: FileRead) : Outcome
    }
}

/** Why no passphrase makes [file] a backup to restore, or null when one could. */
private fun unusable(file: VaultParse): String? = when (file) {
    is VaultParse.Sealed -> null
    // Where and how it is damaged is the parser's, for a log; the owner can do nothing with a byte offset.
    is VaultParse.Damaged -> "This file is damaged, so it can't be restored."
    is VaultParse.Unsupported -> "This file was written by a newer version of PassManager. Update the app to open it."
    VaultParse.NotAVault -> "That file isn't a PassManager backup."
}

/** What reading a backup came to, and the file, which is read again when it is applied. */
private class FileRead(val read: ImportRead, val file: TransferFile) {
    val ready: ImportRead.Ready? get() = read as? ImportRead.Ready

    fun letGo() {
        ready?.discard()
        file.close()
    }
}

/** A backup that is made, and how many damaged attachments it is without. */
class PendingExport(val file: TransferFile, val attachmentsLeftOut: Int)

private const val Unreadable = "That file couldn't be read."
