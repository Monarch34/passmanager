package com.passmanager.vault

/** Where attachments live: one file each, named by its id. */
public interface BlobFileStore {
    /** Every attachment on this device, and no other file, in any order. */
    public fun list(): List<String>

    public fun read(id: String): ByteArray

    /** The first [maxBytes], or all of a shorter one. Must not read the rest. */
    public fun readPrefix(id: String, maxBytes: Int): ByteArray

    public fun write(id: String, bytes: ByteArray)

    public fun delete(id: String)

    /**
     * Removes the files an interrupted write left, which [list] does not name. Called under the
     * vault's lock or once the vault is deleted, never beside a write in progress.
     */
    public fun sweepUnfinished()
}

public class Attachment(
    public val id: String,
    public val filename: String,
    public val mimeType: String,
    public val size: Long,
    public val createdAt: Long,
    /** Already decrypted; null if there is none. */
    public val thumbnail: ByteArray?,
)
