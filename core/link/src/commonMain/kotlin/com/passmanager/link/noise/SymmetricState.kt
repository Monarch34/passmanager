package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import com.passmanager.crypto.hash.Sha256Length
import com.passmanager.crypto.hash.sha256
import com.passmanager.crypto.kdf.hkdfSha256
import com.passmanager.crypto.wipe

/**
 * A Noise `SymmetricState` (§5.2): the chaining key, the transcript hash, and the cipher
 * they feed.
 *
 * Everything that makes a Noise handshake more than "do a DH and hash it" is in the two
 * mixes here. `MixHash` folds every byte that crossed the wire — and the prologue, which
 * here is the QR the phone scanned — into `h`, so the two ends can only finish with equal
 * hashes if they saw identical transcripts; that hash is what the SAS is derived from.
 * `MixKey` ratchets the chaining key through HKDF at every DH, so each transport key
 * depends on every DH that came before it.
 *
 * Noise's HKDF is RFC 5869's with an empty `info` and two output blocks, which is exactly
 * what `core/crypto`'s `hkdfSha256` produces when asked for 64 bytes; there is no second
 * implementation here.
 */
internal class SymmetricState(protocolName: String) {

    private var chainingKey: ByteArray
    private var hash: ByteArray
    val cipher = CipherState()

    val handshakeHash: ByteArray get() = hash.copyOf()

    init {
        val name = protocolName.encodeToByteArray()
        require(name.size <= Sha256Length) { "protocol names longer than the hash are not used here" }
        // Shorter than HASHLEN: the name padded with zeros, as §5.2 defines for this case.
        hash = ByteArray(Sha256Length).also { name.copyInto(it) }
        chainingKey = hash.copyOf()
    }

    fun mixHash(data: ByteArray) {
        val input = ByteArray(hash.size + data.size)
        hash.copyInto(input)
        data.copyInto(input, hash.size)
        hash = sha256(input)
        input.wipe()
    }

    /** `ck, k = HKDF(ck, inputKeyMaterial)`; the key installs into [cipher] with a zero nonce. */
    fun mixKey(inputKeyMaterial: Secret) {
        val derived = hkdfSha256(inputKeyMaterial, salt = chainingKey, info = Empty, length = 2 * Sha256Length)
        derived.reveal { out ->
            chainingKey.wipe()
            chainingKey = out.copyOfRange(0, Sha256Length)
            cipher.initializeKey(Secret.adopt(out.copyOfRange(Sha256Length, 2 * Sha256Length)))
        }
        derived.destroy()
    }

    fun encryptAndHash(plaintext: ByteArray): ByteArray {
        val ciphertext = cipher.encryptWithAd(hash, plaintext)
        mixHash(ciphertext)
        return ciphertext
    }

    fun decryptAndHash(ciphertext: ByteArray): Secret? {
        val plaintext = cipher.decryptWithAd(hash, ciphertext) ?: return null
        mixHash(ciphertext)
        return plaintext
    }

    /** Two fresh cipher states, one per direction; the chaining key is erased afterwards. */
    fun split(): Pair<CipherState, CipherState> {
        val derived = Secret.of(Empty).use { hkdfSha256(it, salt = chainingKey, info = Empty, length = 2 * Sha256Length) }
        val first = CipherState()
        val second = CipherState()
        derived.reveal { out ->
            first.initializeKey(Secret.adopt(out.copyOfRange(0, Sha256Length)))
            second.initializeKey(Secret.adopt(out.copyOfRange(Sha256Length, 2 * Sha256Length)))
        }
        derived.destroy()
        destroy()
        return first to second
    }

    fun destroy() {
        chainingKey.wipe()
        cipher.destroy()
    }

    private companion object {
        val Empty = ByteArray(0)
    }
}
