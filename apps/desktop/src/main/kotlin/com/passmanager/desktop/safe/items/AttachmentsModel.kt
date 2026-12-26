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

/** The files kept with an entry: listing them, adding one, opening one, removing one. */
class AttachmentsModel(private val access: VaultAccess, private val chosen: ChosenFiles) {

    /** Goes up with every file added or removed, so whoever shows a list knows to read it again. */
    var changes by mutableIntStateOf(0)
        private set

    /** A backup brought attachments, to any entry. */
    fun restored() {
        changes++
    }

    /**
     * Hands [item]'s attachments to [show]. Every attachment on the machine has its header read to
     * find the ones that belong here, which is the cost of an attachment naming its item rather
     * than the other way round.
     */
    fun list(item: VaultItem, show: (List<Attachment>) -> Unit) {
        val open = access.sessions.session ?: return
        access.read("This entry's attachments couldn't be read.", work = { open.attachments(item.id) }, done = show)
    }

    /**
     * Reads a file the owner picked and seals it onto [item]. One over the limit is refused before
     * it is read whole (R-ATTACH-01), and the bytes of any other are erased as soon as they are sealed.
     */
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
                // Made while the bytes are at hand: afterwards, drawing a row would mean
                // decrypting the whole attachment again.
                thumbnail = Thumbnails.of(bytes),
            )
        }
    }

    fun delete(attachment: Attachment) =
        change("The attachment couldn't be removed. Try again.") { it.deleteAttachment(attachment.id) }

    /**
     * The picture [attachment] is, or null when it can't be drawn: it is damaged, or it is no
     * picture. The decrypted bytes are erased before this returns.
     */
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

    /** Writes [attachment] where the owner chose, in the clear; the viewer says that it isn't encrypted. */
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
