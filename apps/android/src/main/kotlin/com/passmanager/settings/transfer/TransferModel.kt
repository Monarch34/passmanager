package com.passmanager.settings.transfer

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.TransferFile
import com.passmanager.data.copyAtMost
import com.passmanager.data.describe
import com.passmanager.design.readableSize
import com.passmanager.format.PmVault
import com.passmanager.format.VaultParse
import com.passmanager.session.Refusal
import com.passmanager.session.VaultAccess
import com.passmanager.vault.AttachmentDeleted
import com.passmanager.vault.BackupTooLarge
import com.passmanager.vault.ImportPreview
import com.passmanager.vault.ImportRead
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException

/** What it holds between two taps is vault contents outside the vault, so it is let go of when the vault locks. */
class TransferModel(
    private val resolver: ContentResolver,
    private val access: VaultAccess,
    /** The application's own, and kept out of the phone's backups. */
    private val folder: File,
    /** The largest file an import reads (R-IMPORT-02). */
    private val maxImportBytes: Int,
    private val onImported: () -> Unit,
) {
    private val sessions = access.sessions
    private val failure = access.failure

    init {
        sessions.onLocked {
            discardImport()
            refuseCost()
            discardExport()
        }
    }

    var pendingExport by mutableStateOf<PendingExport?>(null)
        private set

    var writing by mutableStateOf(false)
        private set

    var restoring by mutableStateOf(false)
        private set

    /** A picked file while it is copied here, which a cloud's may take a while. */
    private var coming by mutableStateOf<Pick?>(null)

    val fetching: Boolean get() = coming != null

    /** A picked backup while its passphrase is asked for. */
    private var picked by mutableStateOf<TransferFile?>(null)

    val asksPassphrase: Boolean get() = picked != null

    /** What was wrong with the passphrase typed last (R-FLOW-20). */
    var passphraseProblem by mutableStateOf<String?>(null)
        private set

    private var pendingImport by mutableStateOf<FileRead?>(null)

    val importPreview: ImportPreview? get() = pendingImport?.ready?.preview

    fun export(passphrase: String) {
        val open = sessions.session ?: return
        access.derive(
            failed = "The backup couldn't be made. Check that the phone has free storage, then try again.",
            work = {
                holding { file ->
                    val leftOut = try {
                        Secret.ofUtf8(passphrase).use { secret -> open.export(secret, maxBytes = maxImportBytes) { file.write(it) } }
                    } catch (_: AttachmentDeleted) {
                        throw Refusal("An attachment was deleted while the backup was being made. Make the backup again.")
                    } catch (_: BackupTooLarge) {
                        throw Refusal(
                            "This vault's attachments are too large for one backup. A backup may be " +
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

    /** Closes the new file if [work] fails. */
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
     * The provider's exception is not shown: the path it names can say more than the owner meant to show
     * (R-FLOW-11). What was written of a backup that failed is deleted (R-EXPORT-04). One that is short of an
     * attachment says so once it is saved (R-EXPORT-01), and [onSaved] does not run then.
     */
    fun writeExport(uri: Uri, onSaved: () -> Unit) {
        val export = pendingExport ?: return lockedMeanwhile(uri)
        pendingExport = null
        writing = true
        access.write(
            failed = "The backup couldn't be saved there. Choose another place.",
            work = {
                export.file.use { save(it, uri) }
                // Thrown so that it is said even on the lock screen: the backup is there by now.
                if (export.attachmentsLeftOut > 0) {
                    throw Refusal("The backup was saved without ${damagedAttachments(export.attachmentsLeftOut)}.")
                }
            },
            settled = { writing = false },
        ) { onSaved() }
    }

    /** The vault locked behind the picker, and the backup went with it. The empty document the picker made does not stay. */
    private fun lockedMeanwhile(uri: Uri) {
        access.write(LockedMeanwhile, work = { if (isEmpty(uri)) delete(uri) }) {}
        failure.say(LockedMeanwhile)
    }

    private fun save(file: TransferFile, uri: Uri) {
        // The picker makes an empty document. One with something in it is an older backup, and stays until this
        // one has begun to replace it.
        val empty = isEmpty(uri)
        var begun = false
        try {
            open(uri, empty).use {
                begun = true
                file.copyTo(it)
            }
        } catch (e: Exception) {
            if (empty || begun) delete(uri)
            throw e
        }
    }

    private fun delete(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Exception) {
            // The provider deletes nothing. The owner is still told that this is not a backup.
        }
    }

    /** Not every provider says the size. A document that cannot be read either is not taken for empty. */
    private fun isEmpty(uri: Uri): Boolean = try {
        val size = resolver.describe(uri).size
        if (size != null) size == 0L else resolver.openInputStream(uri)?.use { it.read() } == -1
    } catch (_: Exception) {
        false
    }

    /**
     * "t" cuts off the end of a longer, older backup, which would make this one damaged. An [empty] document has
     * nothing to cut, so it does without where the provider knows no "t".
     */
    private fun open(uri: Uri, empty: Boolean): OutputStream {
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: Exception) {
            if (!empty) throw e
            resolver.openOutputStream(uri, "w")
        }
        return stream ?: throw IOException("the provider gave no stream")
    }

    fun discardExport() {
        pendingExport?.file?.close()
        pendingExport = null
    }

    /** Set while the owner decides about a file costlier than this app's own exports (R-IMPORT-03). */
    var askedCost by mutableStateOf<Argon2Parameters?>(null)
        private set

    /** What [askedCost] is about; let go of with the answer or the lock. */
    private var asked: Outcome.Asked? = null

    /**
     * What is wrong with the file itself is said now: under a passphrase it would read as if that were wrong
     * (R-IMPORT-12). The read stops one byte past [maxImportBytes], whatever the provider declared (R-IMPORT-02).
     */
    fun pickImport(uri: Uri) {
        if (sessions.session == null) return
        discardImport()
        failure.clear()
        val pick = Pick()
        coming = pick
        access.read(
            Unreadable,
            work = {
                try {
                    holding { file ->
                        copy(uri, file, pick)
                        unusable(PmVault.parse(file))?.let { throw Refusal(it) }
                        file
                    }
                } catch (e: Throwable) {
                    // What was wrong with a file nobody waits for any more is not said.
                    throw if (pick.givenUp) CancellationException("given up") else e
                }
            },
            dropped = TransferFile::close,
            awaited = { !pick.givenUp },
            settled = { if (coming === pick) coming = null },
        ) { if (pick.givenUp) it.close() else picked = it }
    }

    /** After a mistyped passphrase the file stays [picked] for the next one. */
    fun readImport(passphrase: String) {
        val open = sessions.session ?: return
        val file = picked ?: return
        passphraseProblem = null
        access.derive(
            failed = Unreadable,
            work = {
                val secret = Secret.ofUtf8(passphrase)
                try {
                    val read = open.read(file, secret, System.currentTimeMillis())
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
                    is Outcome.Asked -> {
                        asked = result
                        askedCost = result.cost
                    }
                    is Outcome.Read -> preview(result.import)
                }
            },
        )
    }

    /** Derives at exactly the cost that was agreed to. */
    fun agreeToCost() {
        val open = sessions.session ?: return
        val agreed = asked ?: return
        // The work erases the passphrase, so it is handed over only when that runs.
        if (access.deriving) return
        asked = null
        askedCost = null
        access.derive(
            failed = Unreadable,
            work = {
                try {
                    val read = agreed.passphrase.use {
                        open.readWithConsent(agreed.file, it, System.currentTimeMillis(), agreed.cost)
                    }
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

    fun refuseCost() {
        asked?.letGo()
        asked = null
        askedCost = null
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

    private fun copy(uri: Uri, file: TransferFile, pick: Pick) {
        val declared = resolver.describe(uri).size
        if (declared != null && declared > maxImportBytes) throw tooLarge()
        val stream = resolver.openInputStream(uri) ?: throw IOException("the provider gave no stream")
        try {
            val all = stream.use {
                it.copyAtMost(maxImportBytes) { bytes, count ->
                    if (pick.givenUp) throw IOException("nobody waits for this file")
                    file.write(bytes, count)
                }
            }
            if (!all) throw tooLarge()
        } catch (_: TransferFile.NoRoom) {
            throw Refusal("The phone doesn't have enough free storage to open this backup.")
        }
    }

    private fun tooLarge() =
        Refusal("This file is larger than the ${readableSize(maxImportBytes.toLong())} a backup may be.")

    private fun preview(import: FileRead) {
        val read = import.read
        if (read !is ImportRead.Ready && read != ImportRead.WrongPassphrase) import.letGo()
        when (read) {
            is ImportRead.Ready -> pendingImport = import
            // An edited file gets the same answer: telling the two apart would tell a forger whether it was sound.
            ImportRead.WrongPassphrase -> {
                picked = import.file
                passphraseProblem = "That passphrase doesn't open this file."
            }
            ImportRead.Incomplete -> failure.say(
                "This file is missing attachments it says it carries, so restoring it would " +
                    "quietly lose them. Use an unaltered copy.",
            )
            // None of these should get here: pickImport refuses the first three, and agreeToCost asks at the cost shown.
            is ImportRead.Damaged, is ImportRead.Unsupported, ImportRead.NotAVault, is ImportRead.NeedsConsent ->
                failure.say(Unreadable)
        }
    }

    /**
     * Takes no turn, so that the phone can be locked and entries saved while the attachments are being written
     * (R-IMPORT-08). [onRestored] runs once all of it is in, when there was something to restore.
     */
    fun applyImport(onRestored: () -> Unit) {
        val import = pendingImport ?: return
        // Of a window that is gone since. The two would share [unfinished].
        if (restoresUnderWay.get() > 0) {
            failure.say("Another backup is still being restored. Try again in a moment.")
            return
        }
        pendingImport = null
        // One that changes nothing is still applied: it brings which entries it knows to be deleted, so that an
        // older backup doesn't bring them back. That is no restore, and nothing is said of it.
        val restores = import.ready?.preview?.isEmpty == false
        restoring = restores
        access.write(
            failed = "The backup couldn't be restored. Check that the phone has free storage, then try again.",
            work = {
                restoresUnderWay.incrementAndGet()
                try {
                    restore(import)
                } finally {
                    restoresUnderWay.decrementAndGet()
                    import.letGo()
                }
            },
            settled = {
                restoring = false
                onImported()
            },
            done = { if (restores) onRestored() },
        )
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

    /** There while attachments are missing: one is being written, or was cut off. */
    private val unfinished = File(folder, "restore.unfinished")

    /** Said once (R-IMPORT-10). */
    fun sayIfCutOff() {
        if (restoresUnderWay.get() == 0 && unfinished.delete()) {
            failure.say(
                "The last restore was cut off, so some attachments may be missing. " +
                    "Restore the same backup again to add them.",
            )
        }
    }

    fun discardImport() {
        coming?.givenUp = true
        coming = null
        picked?.close()
        picked = null
        passphraseProblem = null
        pendingImport?.letGo()
        pendingImport = null
    }
}

private const val LockedMeanwhile = "The vault locked before the backup was saved. Make the backup again."

/** [givenUp] is read by the thread that copies the file. */
private class Pick {
    @Volatile var givenUp = false
}

/** Null when a passphrase could open it. */
private fun unusable(file: VaultParse): String? = when (file) {
    is VaultParse.Sealed -> null
    // Where it is damaged is for a log: the owner can do nothing with a byte offset.
    is VaultParse.Damaged -> "This file is damaged, so it can't be restored."
    is VaultParse.Unsupported -> "This file was written by a newer version of PassManager. Update the app to open it."
    VaultParse.NotAVault -> "That file isn't a PassManager backup."
}

/** [file] is read again when the import is applied. */
private class FileRead(val read: ImportRead, val file: TransferFile) {
    val ready: ImportRead.Ready? get() = read as? ImportRead.Ready

    fun letGo() {
        ready?.discard()
        file.close()
    }
}

/** [attachmentsLeftOut] counts the damaged attachments it is without. */
class PendingExport(val file: TransferFile, val attachmentsLeftOut: Int)

private fun damagedAttachments(count: Int): String =
    if (count == 1) "1 damaged attachment that can't be read" else "$count damaged attachments that can't be read"

/** The process's, not a model's: a restore goes on when its activity ends (R-IMPORT-08). */
internal val restoresUnderWay = AtomicInteger()

private const val Unreadable = "That file couldn't be read."
