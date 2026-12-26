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

/** Between two clicks it holds vault contents outside the vault, an export or an import with its key, so a lock lets go of them. */
class TransferModel(
    private val access: VaultAccess,
    private val exportKdf: Argon2Parameters,
    /** For this application's own files. */
    private val folder: File,
    private val maxImportBytes: Int,
    private val chosen: ChosenFiles,
    private val onImported: () -> Unit,
) {
    private val sessions = access.sessions
    private val outcome = access.outcome

    val busy: Boolean get() = access.deriving || restoring

    var restoring by mutableStateOf(false)
        private set

    var pendingExport by mutableStateOf<PendingExport?>(null)
        private set

    private var picked by mutableStateOf<TransferFile?>(null)

    val asksPassphrase: Boolean get() = picked != null

    /** What was wrong with the passphrase typed last. */
    var passphraseProblem by mutableStateOf<String?>(null)
        private set

    var pickedName = ""
        private set

    private var pendingImport by mutableStateOf<FileRead?>(null)

    val importPreview: ImportPreview? get() = pendingImport?.ready?.preview

    /** The cost of a file costlier than this app's exports, while the owner decides whether to spend it; else null. */
    val askedCost: Argon2Parameters? get() = asked?.cost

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

    /** Closes the file if [work] fails. */
    private inline fun <T> holding(work: (TransferFile) -> T): T {
        val file = TransferFile(folder)
        try {
            return work(file)
        } catch (e: Throwable) {
            file.close()
            throw e
        }
    }

    fun writeExport(destination: File) {
        val export = pendingExport ?: return
        pendingExport = null
        access.write(
            failed = "The backup couldn't be saved. Choose another place.",
            work = {
                export.file.use { chosen.write(destination, it::copyTo) }
                // Thrown so that it is said even on the lock screen; the backup is there by now.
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

    fun discardExport() {
        pendingExport?.file?.close()
        pendingExport = null
    }

    /** Refuses now what no passphrase can fix: said later, it would read as a wrong passphrase. */
    fun pickImport(from: File) {
        val open = sessions.session ?: return
        if (busy) return
        // The file before this one is over, and its keys go.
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

    /** A mistyped passphrase leaves the file for the next try. */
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

    /** A copy, so that what is applied is what was previewed, whatever happens to [from] in between. */
    private fun copy(from: File, to: TransferFile, whileOpen: VaultSession) {
        try {
            val all = from.length() <= maxImportBytes && from.inputStream().use {
                it.copyAtMost(maxImportBytes) { bytes, count ->
                    // Otherwise the safe could not be opened again until this copy, which nobody waits for, was done.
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

    /** Derives at exactly [askedCost]. */
    fun agreeToCost() {
        val open = sessions.session ?: return
        val agreed = asked ?: return
        // Only the derivation erases the passphrase, so it is handed over only when that will run.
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

    /** Also when the safe locks: the passphrase goes. */
    fun refuseCost() {
        asked?.letGo()
        asked = null
    }

    private fun preview(import: FileRead) {
        val read = import.read
        if (read !is ImportRead.Ready && read != ImportRead.WrongPassphrase) import.letGo()
        when (read) {
            is ImportRead.Ready -> pendingImport = import
            // An edited file gets the same answer.
            ImportRead.WrongPassphrase -> {
                picked = import.file
                passphraseProblem = "That passphrase doesn't open this file."
            }
            ImportRead.Incomplete -> outcome.refuse(
                "This file is missing attachments it says it carries, so restoring it would quietly " +
                    "lose them. Use an unaltered copy.",
            )
            // Not expected here: pickImport refuses the first three, and agreeToCost agrees to the cost that was shown.
            is ImportRead.Damaged, is ImportRead.Unsupported, ImportRead.NotAVault, is ImportRead.NeedsConsent ->
                outcome.refuse(Unreadable)
        }
    }

    /**
     * Derives nothing and takes no turn, so the safe can be locked and entries saved while attachments are still being
     * written. Closing the window waits for them.
     */
    fun applyImport() {
        val import = pendingImport ?: return
        if (busy) return
        pendingImport = null
        // An import that changes nothing still brings which entries were deleted, so that an older backup cannot bring them back.
        // That is no restore, so nothing is said.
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

    /** Exists while attachments are missing: a restore is running, or one was cut off. */
    private val unfinished = File(folder, "restore.unfinished")

    fun sayIfCutOff() {
        if (!restoring && unfinished.delete()) {
            outcome.refuse(
                "The last restore was cut off, so some attachments may be missing. " +
                    "Restore the same backup again to add them.",
            )
        }
    }

    fun discardImport() {
        picked?.close()
        picked = null
        passphraseProblem = null
        pendingImport?.letGo()
        pendingImport = null
    }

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

/** Why no passphrase can open [file]; null when one could. */
private fun unusable(file: VaultParse): String? = when (file) {
    is VaultParse.Sealed -> null
    is VaultParse.Damaged -> "This file is damaged, so it can't be restored."
    is VaultParse.Unsupported -> "This file was written by a newer version of PassManager. Update the app to open it."
    VaultParse.NotAVault -> "That file isn't a PassManager backup."
}

/** The file is read again when the import is applied. */
private class FileRead(val read: ImportRead, val file: TransferFile) {
    val ready: ImportRead.Ready? get() = read as? ImportRead.Ready

    fun letGo() {
        ready?.discard()
        file.close()
    }
}

class PendingExport(val file: TransferFile, val attachmentsLeftOut: Int)

private const val Unreadable = "That file couldn't be read."
