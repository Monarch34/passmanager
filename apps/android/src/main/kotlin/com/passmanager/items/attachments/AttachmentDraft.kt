package com.passmanager.items.attachments

import androidx.compose.runtime.mutableStateListOf
import com.passmanager.crypto.Secret
import com.passmanager.vault.Attachment

/**
 * A file picked in the editor and not yet in the vault (R-ATTACH-06). The editor, a save and the viewer may
 * hold it at once. The bytes are wiped when the last of them lets go, so that none has them erased from
 * under it.
 */
internal class PendingAttachment(val attachment: Attachment, private val content: Secret) {

    /** The editor, from the start, and whatever [hold]s it since. */
    private var holders = 1
    private var discarded = false

    /**
     * The vault's name for it once sealed. A save tried again skips it, and a tile taken away afterwards is
     * removed from the vault under this name.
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

    /** The editor is done with it. Only the first call counts. */
    fun discard() {
        synchronized(this) {
            if (discarded) return
            discarded = true
        }
        release()
    }

    /** Null when the bytes are already gone. */
    fun <R> whileHeld(block: (Secret) -> R): R? {
        if (!hold()) return null
        try {
            return block(content)
        } finally {
            release()
        }
    }
}

/** What an editor shows, and did since it opened (R-ATTACH-06). Nothing here touches the vault before Save. */
internal class AttachmentDraft {

    /** What the vault holds for the entry, as last listed. */
    val saved = mutableStateListOf<Attachment>()

    val added = mutableStateListOf<PendingAttachment>()

    /** By the vault's name for them. */
    val removed = mutableStateListOf<String>()

    var closed = false
        private set

    val shown: List<Attachment> get() = saved.filterNot { it.id in removed } + added.map { it.attachment }

    val changed: Boolean get() = added.isNotEmpty() || removed.isNotEmpty()

    /** Null for a tile already in the vault. */
    fun picked(tile: Attachment): PendingAttachment? = added.firstOrNull { it.attachment.id == tile.id }

    /** Discards a file that was still being read when the editor closed. */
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

    fun close() {
        closed = true
        added.forEach(PendingAttachment::discard)
        added.clear()
    }
}
