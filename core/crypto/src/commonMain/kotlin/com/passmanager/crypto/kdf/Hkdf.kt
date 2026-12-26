package com.passmanager.crypto.kdf

import com.passmanager.crypto.Secret
import com.passmanager.crypto.mac.platformHmacSha256
import com.passmanager.crypto.wipe

/**
 * HKDF-SHA-256 (RFC 5869), extract and expand. Never for a passphrase: guessing would cost one hash.
 *
 * @param salt not secret; empty means a block of zeros, not a skipped extract step.
 * @param info a different, versioned label for each use, so that the keys are independent.
 * @return the derived key, which the caller erases.
 */
public fun hkdfSha256(
    inputKeyMaterial: Secret,
    salt: ByteArray,
    info: ByteArray,
    length: Int,
): Secret {
    require(length in 1..MaxOutputLength) {
        "requested $length bytes; HKDF-SHA-256 produces 1..$MaxOutputLength"
    }

    val pseudoRandomKey = inputKeyMaterial.reveal { ikm ->
        platformHmacSha256(if (salt.isEmpty()) ByteArray(HashLength) else salt, ikm)
    }

    val out = ByteArray(length)
    var previous = ByteArray(0)
    var written = 0
    var counter = 1
    while (written < length) {
        // T(n) = HMAC(PRK, T(n-1) || info || n)
        val input = ByteArray(previous.size + info.size + 1)
        previous.copyInto(input)
        info.copyInto(input, previous.size)
        input[input.size - 1] = counter.toByte()

        previous.wipe()
        previous = platformHmacSha256(pseudoRandomKey, input)
        input.wipe()

        val take = minOf(HashLength, length - written)
        previous.copyInto(out, written, 0, take)
        written += take
        counter++
    }

    previous.wipe()
    pseudoRandomKey.wipe()
    return Secret.adopt(out)
}

private const val HashLength = 32

/** The block counter is one byte. */
private const val MaxOutputLength = 255 * HashLength
