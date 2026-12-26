package com.passmanager.vault

/**
 * Where attachments live. One file each, named by identifier.
 *
 * Separate from [VaultFileStore] because the access patterns have nothing in common: the
 * vault is one file read whole and rewritten whole, and attachments are many files, mostly
 * never read, occasionally read in part.
 *
 * [readPrefix] is the reason this is not simply a map of identifier to bytes. Listing an
 * item's attachments needs each one's name, size and thumbnail and none of their contents,
 * and reading five megabytes to draw a row would make opening an item with a few scans
 * attached noticeably slow for no reason.
 */
public interface BlobFileStore {
    /** Every attachment on this device, by identifier, and no other file. Order is not significant. */
    public fun list(): List<String>

    public fun read(id: String): ByteArray

    /**
     * The first [maxBytes] of an attachment, or all of it if it is shorter. Implementations
     * must not read the rest.
     */
    public fun readPrefix(id: String, maxBytes: Int): ByteArray

    public fun write(id: String, bytes: ByteArray)

    public fun delete(id: String)

    /**
     * Removes what a write that never finished left behind: files [list] does not name, so
     * nothing else would ever take them away. Called under the vault's lock, or once the vault
     * is deleted: never beside a write in progress.
     */
    public fun sweepUnfinished()
}

/** An attachment, as a list needs it: everything but the bytes. */
public class Attachment(
    public val id: String,
    public val filename: String,
    public val mimeType: String,
    public val size: Long,
    public val createdAt: Long,
    /** A small preview, already decrypted. Null if the attachment has none. */
    public val thumbnail: ByteArray?,
)
