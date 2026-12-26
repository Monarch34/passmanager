package com.passmanager.items.attachments

import androidx.compose.runtime.mutableStateListOf
import com.passmanager.crypto.Secret
import com.passmanager.vault.Attachment

/**
 * A file picked in the editor and not yet in the vault (R-ATTACH-06): what its tile shows, and
 * its bytes, held until Save seals them or the editor lets them go.
 *
 * More than one may hold it at once, and any of them may finish first. The editor holds it
 * for as long as its tile is there; a save or the viewer holds it off the drawing thread for
 * as long as that takes. Back can close the editor in the middle of a save, and a lock closes
 * it whenever it comes, so the bytes are wiped when the last holder lets go rather than when
 * the editor does: nothing is ever handed an array erased from under it.
 */
internal class PendingAttachment(val attachment: Attachment, private val content: Secret) {

    /** The editor, from the start, and anything that [hold]s it since. */
    private var holders = 1
    private var discarded = false

    /**
     * What the vault calls it once a save has sealed it. A save that fails after this one went
     * in is retried without sealing it twice, and a tile taken away afterwards is removed from
     * the vault under this name.
     */
    @Volatile
    var sealedAs: String? = null

    /** Keeps the bytes until [release]. False when they are already gone. */
    fun hold(): Boolean = synchronized(this) {
        if (holders > 0) holders++
        holders > 0
    }

    fun release() {
        synchronized(this) {
            holders--
            if (holders == 0) content.destroy()
        }
    }

    /** The editor is done with it: the tile was taken away, or the editor closed. Said once. */
    fun discard() {
        synchronized(this) {
            if (discarded) return
            discarded = true
        }
        release()
    }

    /** Runs [block] with the bytes, or returns null when they are already gone. */
    fun <R> whileHeld(block: (Secret) -> R): R? {
        if (!hold()) return null
        try {
            return block(content)
        } finally {
            release()
        }
    }
}

/**
 * The attachments an editor shows, and what was done to them since it opened (R-ATTACH-06).
 *
 * Nothing here touches the vault, the same as with every field the editor holds. A file
 * picked is read and kept here; a file removed is only no longer shown. Save hands both to
 * the model with the entry. An editor closed without saving lets what it kept go, and the
 * vault is as it was.
 */
internal class AttachmentDraft {

    /** What the vault holds for the entry, as last listed. */
    val saved = mutableStateListOf<Attachment>()

    /** Picked here, in the order they were. */
    val added = mutableStateListOf<PendingAttachment>()

    /** Taken off here, by the vault's name for them. */
    val removed = mutableStateListOf<String>()

    private var closed = false

    val shown: List<Attachment> get() = saved.filterNot { it.id in removed } + added.map { it.attachment }

    /** True once a file was added or removed. Asked, with the fields, before the editor closes. */
    val changed: Boolean get() = added.isNotEmpty() || removed.isNotEmpty()

    /** The picked file behind a tile, or null for one already in the vault. */
    fun picked(tile: Attachment): PendingAttachment? = added.firstOrNull { it.attachment.id == tile.id }

    /** Keeps a file just read, unless the editor closed while it was being read. */
    fun add(file: PendingAttachment) {
        if (closed) file.discard() else added += file
    }

    fun remove(tile: Attachment) {
        val file = picked(tile)
        if (file == null) {
            removed += tile.id
            return
        }
        added -= file
        file.sealedAs?.let { removed += it }
        file.discard()
    }

    /** The editor is gone. */
    fun close() {
        closed = true
        added.forEach(PendingAttachment::discard)
        added.clear()
    }
}
