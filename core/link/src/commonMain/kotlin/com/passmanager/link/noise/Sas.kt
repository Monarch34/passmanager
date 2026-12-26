package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.hkdfSha256

/**
 * The short authentication string both screens show after the code is verified.
 *
 * Six decimal digits derived from two things: the handshake hash — Noise's channel-binding
 * value (§11.2), equal on both ends only if they saw the same transcript — and the six-digit
 * code the phone drew. Binding the code is what defeats a relay: an attacker sitting between
 * the two, with one handshake toward each, would otherwise choose its ephemeral toward the
 * desktop until the two hashes yield the same six digits, and a few hundred thousand
 * handshakes is an afternoon on a LAN. With the code in the derivation, both handshakes are
 * fixed before the attacker learns the code, so its SAS on the desktop is random relative
 * to the phone's and the comparison fails with probability 1 − 10^-6.
 *
 * The consequence for the flow: the desktop can show the SAS only after the code has been
 * typed, and the phone shows it after the code is verified; the user then confirms on the
 * phone that the two match. Six digits is the length people compare correctly at a glance;
 * a longer string is read less carefully, not more.
 *
 * The SAS and the code are two different checks. The code proves the desktop's operator can
 * see the phone; the SAS proves the two ends share a transcript. Neither can do the other's
 * job, and this derivation is the one place they meet.
 */
public object Sas {

    public const val Digits: Int = 6

    private val Salt = "pmlink/2 sas".encodeToByteArray()

    /** The digits, zero-padded, for a completed handshake and a verified code. */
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

    /** `274913` shown as `27 49 13`: pairs are easier to compare across two screens. */
    public fun display(sas: String): String {
        require(sas.length == Digits && sas.all { it in '0'..'9' }) { "not a SAS" }
        return sas.chunked(2).joinToString(" ")
    }
}
