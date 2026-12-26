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

/**
 * Export and import (ADR-0005 M3): taking the vault off the phone, and putting one back.
 *
 * What it holds between two taps — an export, a previewed import with the file's key — is vault
 * contents held outside the vault, so it is let go of the moment the vault locks
 * (`VaultSessionHolder.onLocked`). The files themselves are [TransferFile]s in [folder].
 */
class TransferModel(
    private val resolver: ContentResolver,
    private val access: VaultAccess,
    /** The application's own, and kept out of the phone's backups. */
    private val folder: File,
    /** The largest file an import reads (R-IMPORT-02); tests pass a small one. */
    private val maxImportBytes: Int,
    /** An import changed the vault's entries. */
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

    /** An export, waiting for the user to choose where it goes. */
    var pendingExport by mutableStateOf<PendingExport?>(null)
        private set

    /** Set while an export is on its way to the file the owner chose. */
    var writing by mutableStateOf(false)
        private set

    /** Set while an import is being applied: its attachments can take a while. */
    var restoring by mutableStateOf(false)
        private set

    /** A file that was picked, while it is copied here: a cloud's may take its time. */
    private var coming by mutableStateOf<Pick?>(null)

    val fetching: Boolean get() = coming != null

    /** A backup that was picked, while its passphrase is asked for. */
    private var picked by mutableStateOf<TransferFile?>(null)

    val asksPassphrase: Boolean get() = picked != null

    /** What was wrong with the passphrase typed last, for the question that asks for it again (R-FLOW-20). */
    var passphraseProblem by mutableStateOf<String?>(null)
        private set

    /** An import that has been read and previewed, waiting to be agreed to or refused. */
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
     * Writes the export the user has now chosen a place for, and forgets it either way.
     *
     * A failure is said in one sentence of this model's (R-FLOW-11). The provider's exception
     * names the file it could not write, and that path can say more about the owner than they
     * meant to show anybody looking at the screen.
     *
     * What could be written of a backup that failed is deleted (R-EXPORT-04): half of one looks
     * like a backup until the day it is needed.
     *
     * A backup that is short of an attachment is said once it is saved (R-EXPORT-01): the file
     * is whole and will never say it itself. [onSaved] runs when there is nothing to add.
     */
    fun writeExport(uri: Uri, onSaved: () -> Unit) {
        val export = pendingExport ?: return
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

    private fun save(file: TransferFile, uri: Uri) {
        // The picker makes the document before there is anything to put in it. One that has
        // something in it is an older backup, and stays until this one has begun to replace it.
        val empty = isEmpty(uri)
        var begun = false
        try {
            open(uri, empty).use {
                begun = true
                file.copyTo(it)
            }
        } catch (e: Exception) {
            if (empty || begun) try {
                DocumentsContract.deleteDocument(resolver, uri)
            } catch (_: Exception) {
                // A provider that deletes nothing. The owner is told that this is not a backup.
            }
            throw e
        }
    }

    /** Not every provider says how large a document is. One that cannot be read either is not taken for empty. */
    private fun isEmpty(uri: Uri): Boolean = try {
        val size = resolver.describe(uri).size
        if (size != null) size == 0L else resolver.openInputStream(uri)?.use { it.read() } == -1
    } catch (_: Exception) {
        false
    }

    /**
     * "t" cuts a longer file there short. Without it the end of an older backup would stay behind
     * this one, and the whole would be refused as damaged. An [empty] one has nothing to cut, so
     * it does without where the provider knows no "t".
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

    /**
     * Drops an export the owner gave up. It is the whole vault, sealed but decryptable by whoever
     * knows the passphrase they just typed; there is no reason to keep it.
     */
    fun discardExport() {
        pendingExport?.file?.close()
        pendingExport = null
    }

    /**
     * The cost a file asks for when it is costlier than this app's exports, while the owner
     * decides whether to spend it (R-IMPORT-03). Null when nothing is being asked.
     */
    var askedCost by mutableStateOf<Argon2Parameters?>(null)
        private set

    /** The file and passphrase [askedCost] is about; let go of with the answer or the lock. */
    private var asked: Outcome.Asked? = null

    /**
     * Takes in the file the owner picked, to ask for its passphrase next. What is wrong with it
     * whatever the passphrase is, is said now: under a passphrase, it reads as if that were wrong
     * (R-IMPORT-12).
     *
     * The size is checked before anything is read, from what the provider declares, and the
     * read stops one byte past [maxImportBytes] whatever it declared (R-IMPORT-02): a file from
     * someone else cannot make the phone hold more than that.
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
            settled = { if (coming === pick) coming = null },
        ) { if (pick.givenUp) it.close() else picked = it }
    }

    /** Opens the picked file and previews what importing it would do. A mistyped passphrase leaves it for the next. */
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

    /** The owner agreed to [askedCost]: derive at exactly that cost, then preview. */
    fun agreeToCost() {
        val open = sessions.session ?: return
        val agreed = asked ?: return
        // The passphrase is erased by the work it is handed to, so it is handed over only when that runs.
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

    /** The owner declined, or the vault locked: nothing is derived and the passphrase goes. */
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

    /** Over the limit (R-IMPORT-02), whether the provider said so or the read found out. */
    private fun tooLarge() =
        Refusal("This file is larger than the ${readableSize(maxImportBytes.toLong())} a backup may be.")

    private fun preview(import: FileRead) {
        val read = import.read
        if (read !is ImportRead.Ready && read != ImportRead.WrongPassphrase) import.letGo()
        when (read) {
            is ImportRead.Ready -> pendingImport = import
            // An edited file gets the same answer, for the same reason as an unlock: saying which
            // would tell an attacker whether their forgery was sound.
            ImportRead.WrongPassphrase -> {
                picked = import.file
                passphraseProblem = "That passphrase doesn't open this file."
            }
            ImportRead.Incomplete -> failure.say(
                "This file is missing attachments it says it carries, so restoring it would " +
                    "quietly lose them. Use an unaltered copy.",
            )
            // pickImport let none of the first three through, and agreeToCost asks for no other cost
            // than the one shown; said rather than ignored all the same.
            is ImportRead.Damaged, is ImportRead.Unsupported, ImportRead.NotAVault, is ImportRead.NeedsConsent ->
                failure.say(Unreadable)
        }
    }

    /**
     * Merges the previewed file into the vault. Derives nothing and takes no turn, so the phone can
     * be locked and opened, and entries saved, while the attachments are still being written
     * (R-IMPORT-08). [onRestored] runs once all of it is in, when there was something to restore.
     */
    fun applyImport(onRestored: () -> Unit) {
        val import = pendingImport ?: return
        // One of a window that is gone since. The two would share what says that one was cut off.
        if (restoresUnderWay.get() > 0) {
            failure.say("Another backup is still being restored. Try again in a moment.")
            return
        }
        pendingImport = null
        // One that changes nothing here still leaves which entries it knows to be deleted, so that an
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

    /** There while attachments are missing: a restore is writing them, or one ended before they were all in. */
    private val unfinished = File(folder, "restore.unfinished")

    /** Says once that the last restore ended before every attachment was in (R-IMPORT-10). */
    fun sayIfCutOff() {
        if (restoresUnderWay.get() == 0 && unfinished.delete()) {
            failure.say(
                "The last restore was cut off, so some attachments may be missing. " +
                    "Restore the same backup again to add them.",
            )
        }
    }

    /** The owner gave the import up, left the settings, or the vault locked. */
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

/** One picking of a file; [givenUp] is read by the thread that copies it. */
private class Pick {
    @Volatile var givenUp = false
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

private fun damagedAttachments(count: Int): String =
    if (count == 1) "1 damaged attachment that can't be read" else "$count damaged attachments that can't be read"

/** Restores being written. The process's, not a model's: one goes on when its activity ends (R-IMPORT-08). */
internal val restoresUnderWay = AtomicInteger()

private const val Unreadable = "That file couldn't be read."
