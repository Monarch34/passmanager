package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.hkdfSha256

/**
 * The six digits both screens show once the code is verified, derived from the handshake hash and the code.
 *
 * The code must be part of it: over the hash alone, a relay in the middle could try ephemeral keys until both sides
 * showed the same six digits. With it, both handshakes are fixed before the attacker learns the code.
 */
public object Sas {

    public const val Digits: Int = 6

    private val Salt = "pmlink/2 sas".encodeToByteArray()

    public fun from(handshakeHash: ByteArray, code: String): String {
        require(handshakeHash.size == 32) { "a handshake hash is 32 bytes" }
        require(code.length == Digits && code.all { it in '0'..'9' }) { "a code is six digits" }
        val derived = Secret.of(handshakeHash).use { hkdfSha256(it, Salt, code.encodeToByteArray(), 4) }
        val value = derived.reveal { out ->
            ((out[0].toLong() and 0xff) shl 24) or ((out[1].toLong() and 0xff) shl 16) or
                ((out[2].toLong() and 0xff) shl 8) or (out[3].toLong() and 0xff)
        }
        derived.destroy()
        return (value % 1_000_000).toString().padStart(Digits, '0')
    }

    /** `274913` as `27 49 13`: pairs are easier to compare. */
    public fun display(sas: String): String {
        require(sas.length == Digits && sas.all { it in '0'..'9' }) { "not a SAS" }
        return sas.chunked(2).joinToString(" ")
    }
}
