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

/** Every call does file and crypto work, so never on the main thread. */
class AttachmentsModel(private val resolver: ContentResolver) {

    fun attach(open: VaultSession, item: ItemId, uri: Uri) = sealNow(open, item, read(uri))

    /** Reads at most one byte past the limit, whatever size the provider declares (R-ATTACH-01). */
    internal fun read(uri: Uri): PendingAttachment {
        val described = resolver.describe(uri)
        val declared = described.size
        if (declared != null && declared > PmBlob.MaxContentSize) throw tooLarge()
        val stream = resolver.openInputStream(uri) ?: throw IOException("that file could not be read")
        val bytes = stream.use { it.readAtMost(PmBlob.MaxContentSize) } ?: throw tooLarge()
        return picked(described.name ?: "attachment", resolver.getType(uri) ?: "application/octet-stream", bytes)
    }

    /** For the render harness, which has no content provider to read from. */
    fun attachBytes(open: VaultSession, item: ItemId, filename: String, mimeType: String, bytes: ByteArray) =
        sealNow(open, item, picked(filename, mimeType, bytes))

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
            // Made now: later it would mean decrypting the whole file again.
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

    /** The caller holds [file] until this returns. */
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

    private fun tooLarge() =
        Refusal("This file is larger than the ${readableSize(PmBlob.MaxContentSize.toLong())} an attachment may be.")
}
