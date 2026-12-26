package com.passmanager.items.attachments

import android.content.ContentResolver
import android.net.Uri
import com.passmanager.crypto.Secret
import com.passmanager.data.Thumbnails
import com.passmanager.data.describe
import com.passmanager.data.readAtMost
import com.passmanager.design.readableSize
import com.passmanager.domain.item.ItemId
import com.passmanager.format.PmBlob
import com.passmanager.session.Refusal
import com.passmanager.vault.Attachment
import com.passmanager.vault.VaultSession
import java.io.IOException
import java.util.UUID

/**
 * Attachments (ADR-0005 M4): reading a picked file, and sealing one onto an entry. Every call
 * here does file and crypto work on the open vault it is given, so the caller runs it off the
 * thread that draws.
 */
class AttachmentsModel(private val resolver: ContentResolver) {

    /**
     * Reads a file the user picked and seals it onto an item: the entry's own page, where a
     * file added is added at once.
     */
    fun attach(open: VaultSession, item: ItemId, uri: Uri) = sealNow(open, item, read(uri))

    /**
     * Reads a file the user picked, and puts it nowhere: the editor keeps it until Save
     * (R-ATTACH-06).
     *
     * The size is asked first and checked before anything is read; a provider that does not
     * say, or says wrong, is read at most one byte past the limit (R-ATTACH-01). A file the vault
     * would refuse anyway is never in memory whole, and is refused now, while the owner is
     * still looking at it, rather than at Save.
     */
    internal fun read(uri: Uri): PendingAttachment {
        val described = resolver.describe(uri)
        val declared = described.size
        if (declared != null && declared > PmBlob.MaxContentSize) throw tooLarge()
        val stream = resolver.openInputStream(uri) ?: throw IOException("that file could not be read")
        val bytes = stream.use { it.readAtMost(PmBlob.MaxContentSize) } ?: throw tooLarge()
        return picked(described.name ?: "attachment", resolver.getType(uri) ?: "application/octet-stream", bytes)
    }

    /**
     * Seals bytes already read onto an item. Split from [attach] so the render harness can
     * give an entry a real attachment without a content provider to read it from.
     */
    fun attachBytes(open: VaultSession, item: ItemId, filename: String, mimeType: String, bytes: ByteArray) =
        sealNow(open, item, picked(filename, mimeType, bytes))

    /** What the viewer draws for a file picked and not yet sealed. */
    internal fun preview(file: PendingAttachment): Preview =
        file.whileHeld { previewFrom(file.attachment, it) } ?: Preview.Unavailable("This file is no longer here")

    /** Takes ownership of [bytes]. */
    private fun picked(filename: String, mimeType: String, bytes: ByteArray): PendingAttachment {
        val tile = Attachment(
            // Never a name the vault gives: those are hexadecimal.
            id = "picked-" + UUID.randomUUID(),
            filename = filename,
            mimeType = mimeType,
            size = bytes.size.toLong(),
            createdAt = System.currentTimeMillis(),
            // Made while the bytes are at hand: the tile shows it before anything is sealed,
            // and afterwards making one would mean decrypting the whole file again.
            thumbnail = Thumbnails.of(bytes),
        )
        return PendingAttachment(tile, Secret.adopt(bytes))
    }

    private fun sealNow(open: VaultSession, item: ItemId, file: PendingAttachment) {
        try {
            seal(open, item, file)
        } finally {
            file.discard()
        }
    }

    /** Seals [file] onto the entry [item]; the caller holds it until this returns. */
    internal fun seal(open: VaultSession, item: ItemId, file: PendingAttachment) {
        val tile = file.attachment
        val sealed = file.whileHeld { content ->
            open.attach(
                itemId = item,
                filename = tile.filename,
                mimeType = tile.mimeType,
                content = content,
                createdAt = System.currentTimeMillis(),
                thumbnail = tile.thumbnail,
            )
        } ?: throw IllegalStateException("that file was let go before it was saved")
        file.sealedAs = sealed.id
    }

    /** A file over [PmBlob.MaxContentSize]. */
    private fun tooLarge() =
        Refusal("This file is larger than the ${readableSize(PmBlob.MaxContentSize.toLong())} an attachment may be.")
}
