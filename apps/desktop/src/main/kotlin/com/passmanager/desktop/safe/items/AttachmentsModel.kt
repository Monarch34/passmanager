package com.passmanager.desktop.safe.items

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.passmanager.crypto.Secret
import com.passmanager.design.readableSize
import com.passmanager.desktop.safe.data.ChosenFiles
import com.passmanager.desktop.safe.data.readAtMost
import com.passmanager.desktop.safe.session.Refusal
import com.passmanager.desktop.safe.session.VaultAccess
import com.passmanager.domain.item.VaultItem
import com.passmanager.format.PmBlob
import com.passmanager.vault.Attachment
import com.passmanager.vault.VaultSession
import java.io.File
import java.io.IOException
import java.nio.file.Files

class AttachmentsModel(private val access: VaultAccess, private val chosen: ChosenFiles) {

    /** Goes up with every change, so that a list knows to read itself again. */
    var changes by mutableIntStateOf(0)
        private set

    fun restored() {
        changes++
    }

    /** Slow: reads the header of every attachment, because an attachment names its item and not the other way round. */
    fun list(item: VaultItem, show: (List<Attachment>) -> Unit) {
        val open = access.sessions.session ?: return
        access.read("This entry's attachments couldn't be read.", work = { open.attachments(item.id) }, done = show)
    }

    /** A file over the limit is refused before it is read whole. The bytes are erased once sealed. */
    fun attach(item: VaultItem, file: File) = change(
        "The file couldn't be attached. Check that it can be read and that the disk has free space, then try again.",
    ) { open ->
        val bytes = file.readAtMost(PmBlob.MaxContentSize)
            ?: throw Refusal("This file is larger than the ${readableSize(PmBlob.MaxContentSize.toLong())} an attachment may be.")
        Secret.adopt(bytes).use { content ->
            open.attach(
                itemId = item.id,
                filename = file.name,
                mimeType = file.mimeType(),
                content = content,
                createdAt = access.clock(),
                // Made now: later it would mean decrypting the whole attachment for a row.
                thumbnail = Thumbnails.of(bytes),
            )
        }
    }

    fun delete(attachment: Attachment) =
        change("The attachment couldn't be removed. Try again.") { it.deleteAttachment(attachment.id) }

    /** Shows null when the attachment is damaged or no picture. The decrypted bytes are erased once drawn from. */
    fun image(attachment: Attachment, show: (ImageBitmap?) -> Unit) {
        val open = access.sessions.session ?: return
        access.read(
            "This attachment couldn't be opened.",
            work = {
                open.openAttachment(attachment.id)?.use { it.reveal(::imageBitmap) }
            },
            done = show,
        )
    }

    /** Writes plaintext; the viewer tells the owner so. */
    fun saveCopy(attachment: Attachment, destination: File) {
        val open = access.sessions.session ?: return
        access.write(
            "The copy couldn't be saved. Choose another place.",
            work = {
                val content = open.openAttachment(attachment.id)
                    ?: throw Refusal("This attachment is damaged, so there is nothing to save.")
                content.use { secret -> secret.reveal { chosen.write(destination, it) } }
            },
        ) { access.outcome.tell("Saved a copy to ${destination.name}.") }
    }

    private fun change(failed: String, work: (VaultSession) -> Unit) {
        val open = access.sessions.session ?: return
        access.change(failed, work = { work(open) }) { changes++ }
    }
}

private fun File.mimeType(): String {
    val known = try {
        Files.probeContentType(toPath())
    } catch (_: IOException) {
        null // The type only decides how the attachment is shown.
    }
    return known ?: "application/octet-stream"
}
