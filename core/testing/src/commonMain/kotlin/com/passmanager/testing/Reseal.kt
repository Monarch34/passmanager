package com.passmanager.testing

import com.passmanager.crypto.Secret
import com.passmanager.crypto.aead.AesGcm
import com.passmanager.crypto.kdf.hkdfSha256

/**
 * Replaces the plaintext inside a vault body or an attachment header and seals it again under
 * the file's own key, laid out as docs/architecture/vault-format.md describes.
 *
 * Fuzzing the ciphertext only ever reaches the tag check. Whoever wrote an export knows its
 * passphrase, so anything behind the tag is attacker-controlled too, and this is how a test
 * puts it there. The nonce is reused on purpose: these files never leave the test.
 */
public object Reseal {

    /** [change] gets the body plaintext: a big-endian u32 length, then the JSON. */
    public fun vaultBody(file: ByteArray, vaultKey: Secret, change: (ByteArray) -> ByteArray): ByteArray {
        var record = DescriptorSize + 1
        repeat(file[DescriptorSize].toInt() and 0xff) {
            record += 3 + ((file[record + 1].toInt() and 0xff) shl 8 or (file[record + 2].toInt() and 0xff))
        }
        val associatedData = file.copyOfRange(0, DescriptorSize)
        return hkdfSha256(vaultKey, ByteArray(0), BodyContext, KeySize).use { bodyKey ->
            replace(file, record + 1, bodyKey, associatedData, change)
        }
    }

    /** [change] gets the header JSON of a `.pmb` file. */
    public fun blobHeader(file: ByteArray, vaultKey: Secret, change: (ByteArray) -> ByteArray): ByteArray {
        val id = file.copyOfRange(5, 5 + IdSize)
        val wrapped = 5 + IdSize
        val blobKey = hkdfSha256(vaultKey, ByteArray(0), BlobKeyContext + id, KeySize).use { wrapper ->
            val opened = AesGcm.open(
                wrapper,
                file.copyOfRange(wrapped, wrapped + NonceSize),
                file.copyOfRange(wrapped + NonceSize, wrapped + WrappedKeySize),
                BlobKeyContext + id,
            )
            requireNotNull(opened) { "the vault key does not open this attachment" }
        }
        return blobKey.use { replace(file, wrapped + WrappedKeySize, it, BlobHeaderContext + id, change) }
    }

    /** Rewrites the sealed record whose u32 length starts at [at]. */
    private fun replace(
        file: ByteArray,
        at: Int,
        key: Secret,
        associatedData: ByteArray,
        change: (ByteArray) -> ByteArray,
    ): ByteArray {
        val length = (0 until 4).fold(0) { acc, i -> acc shl 8 or (file[at + i].toInt() and 0xff) }
        val nonce = file.copyOfRange(at + 4, at + 4 + NonceSize)
        val end = at + 4 + length
        val plain = AesGcm.open(key, nonce, file.copyOfRange(at + 4 + NonceSize, end), associatedData)
        val changed = requireNotNull(plain) { "the key does not open this record" }.use { it.reveal(change) }
        val sealed = Secret.adopt(changed).use { AesGcm.seal(key, nonce, it, associatedData) }
        val newLength = NonceSize + sealed.size
        val lengthBytes = ByteArray(4) { (newLength ushr (24 - 8 * it)).toByte() }
        return file.copyOfRange(0, at) + lengthBytes + nonce + sealed + file.copyOfRange(end, file.size)
    }

    private const val DescriptorSize = 31
    private const val IdSize = 16
    private const val KeySize = 32
    private const val NonceSize = 12
    private const val WrappedKeySize = 60
    private val BodyContext = "passmanager.vault-body.v2".encodeToByteArray()
    private val BlobKeyContext = "passmanager.blob-key.v2".encodeToByteArray()
    private val BlobHeaderContext = "passmanager.blob.header.v2".encodeToByteArray()
}
