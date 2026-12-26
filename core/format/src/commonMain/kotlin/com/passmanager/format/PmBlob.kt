package com.passmanager.format

import com.passmanager.crypto.Secret
import com.passmanager.crypto.aead.AesGcm
import com.passmanager.crypto.kdf.hkdfSha256
import com.passmanager.crypto.random.secureRandomBytes
import com.passmanager.crypto.wipe
import com.passmanager.domain.item.ItemId
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * One attachment, as its own file.
 *
 * ```
 * magic "PMB2"          4
 * container             1
 * blobId               16
 * wrappedBlobKey       60      the blob's own key, sealed under one derived from the vault key
 * header record         4 + 12 + sealed     itemId, filename, type, size, thumbnail
 * content record        4 + 12 + sealed     the bytes
 * ```
 *
 * The attachment names its item, not the other way round: a list in the item would lose attachments
 * when another copy of that item wins a merge. The itemId is inside the seal, so only `blobId` can
 * be associated data.
 */
public object PmBlob {

    public val Magic: ByteArray = byteArrayOf('P'.code.toByte(), 'M'.code.toByte(), 'B'.code.toByte(), '2'.code.toByte())

    public const val Container: Int = 1

    public const val IdSize: Int = 16

    /** 5 MiB: sealing holds the attachment and its ciphertext in memory at once. */
    public const val MaxContentSize: Int = 5 * 1024 * 1024

    /** A listing reads this much for every attachment, so it stays small. */
    public const val MaxHeaderSize: Int = 16 * 1024

    /** Everything before the first record: all that [identify] reads and [rewrap] changes. */
    public const val PrefixSize: Int = 4 + 1 + IdSize + 60

    /** Enough of a file to hold the whole header. */
    public const val HeaderPrefixSize: Int = PrefixSize + 4 + AesGcm.NonceSize + MaxHeaderSize + AesGcm.TagSize

    private val KeyContext = "passmanager.blob-key.v2".encodeToByteArray()
    private val HeaderContext = "passmanager.blob.header.v2".encodeToByteArray()
    private val ContentContext = "passmanager.blob.content.v2".encodeToByteArray()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** Returns the whole file. [vaultKey] and [content] stay the caller's to erase. */
    public fun create(
        vaultKey: Secret,
        id: BlobId,
        header: BlobHeader,
        content: Secret,
    ): ByteArray {
        require(content.size <= MaxContentSize) {
            "an attachment is ${content.size} bytes; the limit is $MaxContentSize"
        }

        val headerJson = json.encodeToString(BlobHeader.serializer(), header).encodeToByteArray()
        require(headerJson.size <= MaxHeaderSize) { "the attachment's details are too large" }

        return Secret.random(AesGcm.KeySize).use { blobKey ->
            val wrapped = wrappingKey(vaultKey, id).use { wrapper ->
                val nonce = secureRandomBytes(AesGcm.NonceSize)
                nonce + AesGcm.seal(wrapper, nonce, blobKey, KeyContext + id.bytes)
            }

            val headerNonce = secureRandomBytes(AesGcm.NonceSize)
            val sealedHeader = Secret.adopt(headerJson).use {
                AesGcm.seal(blobKey, headerNonce, it, HeaderContext + id.bytes)
            }
            val contentNonce = secureRandomBytes(AesGcm.NonceSize)
            val sealedContent = AesGcm.seal(blobKey, contentNonce, content, ContentContext + id.bytes)

            val out = ByteArray(
                PrefixSize +
                    4 + AesGcm.NonceSize + sealedHeader.size +
                    4 + AesGcm.NonceSize + sealedContent.size
            )
            var at = 0
            Magic.copyInto(out, at); at += Magic.size
            out.putU8(at, Container); at += 1
            id.bytes.copyInto(out, at); at += IdSize
            wrapped.copyInto(out, at); at += wrapped.size
            out.putU32(at, (AesGcm.NonceSize + sealedHeader.size).toLong()); at += 4
            headerNonce.copyInto(out, at); at += AesGcm.NonceSize
            sealedHeader.copyInto(out, at); at += sealedHeader.size
            out.putU32(at, (AesGcm.NonceSize + sealedContent.size).toLong()); at += 4
            contentNonce.copyInto(out, at); at += AesGcm.NonceSize
            sealedContent.copyInto(out, at)
            out
        }
    }

    /** [bytes] may be a prefix of the file; [HeaderPrefixSize] is always enough. */
    public fun readHeader(vaultKey: Secret, bytes: ByteArray): BlobHeader? {
        val id = identify(bytes) ?: return null
        val record = record(bytes, PrefixSize) ?: return null
        return blobKey(vaultKey, bytes, id)?.use { key ->
            AesGcm.open(key, record.nonce, record.sealed, HeaderContext + id.bytes)?.use { plain ->
                try {
                    json.decodeFromString(BlobHeader.serializer(), plain.reveal { it.decodeToString() })
                } catch (_: SerializationException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: IndexOutOfBoundsException) {
                    null
                }
            }
        }
    }

    /** The caller erases the result. */
    public fun readContent(vaultKey: Secret, bytes: ByteArray): Secret? {
        val id = identify(bytes) ?: return null
        val headerRecord = record(bytes, PrefixSize) ?: return null
        val contentRecord = record(bytes, PrefixSize + 4 + headerRecord.length) ?: return null
        return blobKey(vaultKey, bytes, id)?.use { key ->
            AesGcm.open(key, contentRecord.nonce, contentRecord.sealed, ContentContext + id.bytes)
        }
    }

    /**
     * The same attachment under a different vault key; only the 60 bytes of its wrapped key change.
     *
     * The id stays: it is the associated data of both records, and an import knows an attachment by it.
     * [bytes] may be only the first [PrefixSize] of the file; the result then replaces just those.
     *
     * Null when [fromVaultKey] does not open it, or the file was tampered with.
     */
    public fun rewrap(fromVaultKey: Secret, toVaultKey: Secret, bytes: ByteArray): ByteArray? {
        val id = identify(bytes) ?: return null
        return blobKey(fromVaultKey, bytes, id)?.use { blobKey ->
            val wrapped = wrappingKey(toVaultKey, id).use { wrapper ->
                val nonce = secureRandomBytes(AesGcm.NonceSize)
                nonce + AesGcm.seal(wrapper, nonce, blobKey, KeyContext + id.bytes)
            }
            val out = bytes.copyOf()
            wrapped.copyInto(out, 4 + 1 + IdSize)
            out
        }
    }

    /** Needs no key: the id is also the file's name. */
    public fun identify(bytes: ByteArray): BlobId? {
        if (!bytes.has(0, PrefixSize)) return null
        for (i in Magic.indices) if (bytes[i] != Magic[i]) return null
        if (bytes.u8(4) != Container) return null
        return BlobId(bytes.copyOfRange(5, 5 + IdSize))
    }

    /** The id makes the key differ per attachment, so one cannot be opened as another. */
    private fun wrappingKey(vaultKey: Secret, id: BlobId): Secret =
        hkdfSha256(vaultKey, ByteArray(0), KeyContext + id.bytes, AesGcm.KeySize)

    private fun blobKey(vaultKey: Secret, bytes: ByteArray, id: BlobId): Secret? {
        val at = 4 + 1 + IdSize
        val nonce = bytes.copyOfRange(at, at + AesGcm.NonceSize)
        val sealed = bytes.copyOfRange(at + AesGcm.NonceSize, at + 60)
        return wrappingKey(vaultKey, id).use { wrapper ->
            AesGcm.open(wrapper, nonce, sealed, KeyContext + id.bytes)
        }
    }

    private class Record(val length: Int, val nonce: ByteArray, val sealed: ByteArray)

    private fun record(bytes: ByteArray, at: Int): Record? {
        if (!bytes.has(at, 4)) return null
        val length = bytes.u32(at)
        if (length < (AesGcm.NonceSize + AesGcm.TagSize).toLong()) return null
        if (length > (MaxContentSize + AesGcm.NonceSize + AesGcm.TagSize).toLong()) return null
        val start = at + 4
        if (!bytes.has(start, length.toInt())) return null
        return Record(
            length = length.toInt(),
            nonce = bytes.copyOfRange(start, start + AesGcm.NonceSize),
            sealed = bytes.copyOfRange(start + AesGcm.NonceSize, start + length.toInt()),
        )
    }
}

/**
 * Sixteen random bytes, also the file's name. Not a hash of the content, which would show anyone
 * who can list the directory that two files are equal.
 */
public class BlobId(public val bytes: ByteArray) {

    init {
        require(bytes.size == PmBlob.IdSize) { "a blob id is ${PmBlob.IdSize} bytes" }
    }

    public val hex: String = buildString(bytes.size * 2) {
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            append(HexDigits[value shr 4])
            append(HexDigits[value and 0xf])
        }
    }

    override fun toString(): String = hex

    override fun equals(other: Any?): Boolean = other is BlobId && other.hex == hex

    override fun hashCode(): Int = hex.hashCode()

    public companion object {
        private const val HexDigits = "0123456789abcdef"

        public fun random(): BlobId = BlobId(secureRandomBytes(PmBlob.IdSize))

        public fun parse(hex: String): BlobId? {
            if (hex.length != PmBlob.IdSize * 2) return null
            val bytes = ByteArray(PmBlob.IdSize)
            for (i in bytes.indices) {
                val high = HexDigits.indexOf(hex[2 * i])
                val low = HexDigits.indexOf(hex[2 * i + 1])
                if (high < 0 || low < 0) return null
                bytes[i] = ((high shl 4) or low).toByte()
            }
            return BlobId(bytes)
        }
    }
}

/** All of it is sealed: outside, it would show which item owns which file and how large it is. */
@Serializable
public data class BlobHeader(
    public val itemId: ItemId,
    public val filename: String = "",
    public val mimeType: String = "",
    /** The content's size in bytes, known without decrypting it. */
    public val size: Long = 0,
    public val createdAt: Long = 0,
    /** Base64. */
    public val thumbnail: String? = null,
)
