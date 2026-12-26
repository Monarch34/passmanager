package com.passmanager.crypto.aead

import com.passmanager.crypto.Secret

/**
 * AES-256-GCM, the only cipher here. Its sizes are fixed in code and not read from a file, where an
 * attacker could weaken them.
 *
 * A nonce must never repeat under one key: that gives away the authentication subkey. The caller
 * chooses the nonce.
 */
public object AesGcm {

    public const val KeySize: Int = 32

    public const val NonceSize: Int = 12

    public const val TagSize: Int = 16

    /**
     * Returns the ciphertext followed by the 16-byte tag. [associatedData] is authenticated, not
     * encrypted. [key] and [plaintext] stay the caller's to erase.
     */
    public fun seal(
        key: Secret,
        nonce: ByteArray,
        plaintext: Secret,
        associatedData: ByteArray = EmptyAssociatedData,
    ): ByteArray {
        requireKeyAndNonce(key, nonce)
        return key.reveal { keyBytes ->
            plaintext.reveal { plaintextBytes ->
                platformAesGcmSeal(keyBytes, nonce, plaintextBytes, associatedData)
            }
        }
    }

    /**
     * Null when authentication fails: a wrong key, damage and tampering cannot be told apart.
     * The caller erases the result.
     */
    public fun open(
        key: Secret,
        nonce: ByteArray,
        sealed: ByteArray,
        associatedData: ByteArray = EmptyAssociatedData,
    ): Secret? {
        requireKeyAndNonce(key, nonce)
        // Refused here so that every platform treats a short input alike.
        if (sealed.size < TagSize) return null
        return key.reveal { keyBytes ->
            platformAesGcmOpen(keyBytes, nonce, sealed, associatedData)?.let(Secret::adopt)
        }
    }

    private fun requireKeyAndNonce(key: Secret, nonce: ByteArray) {
        require(key.size == KeySize) { "key is ${key.size} bytes; AES-256-GCM needs $KeySize" }
        require(nonce.size == NonceSize) {
            "nonce is ${nonce.size} bytes; this uses $NonceSize-byte nonces only"
        }
    }

    private val EmptyAssociatedData = ByteArray(0)
}

/** Only [AesGcm] calls these, after checking the sizes. */
internal expect fun platformAesGcmSeal(
    key: ByteArray,
    nonce: ByteArray,
    plaintext: ByteArray,
    associatedData: ByteArray,
): ByteArray

internal expect fun platformAesGcmOpen(
    key: ByteArray,
    nonce: ByteArray,
    sealed: ByteArray,
    associatedData: ByteArray,
): ByteArray?
