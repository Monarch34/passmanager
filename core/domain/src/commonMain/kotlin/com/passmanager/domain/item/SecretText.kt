package com.passmanager.domain.item

import com.passmanager.crypto.Secret
import com.passmanager.domain.text.foldForSearchInPlace
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * A secret field of an item: it can be erased, and it never prints its value. It becomes a `String`,
 * which cannot be erased, only through [reveal] and [revealed] (ADR-0013).
 */
@Serializable(with = SecretTextSerializer::class)
public class SecretText private constructor(private val secret: Secret) {

    public val isEmpty: Boolean get() = secret.size == 0

    /** The text must not outlive [block]. */
    public fun <R> reveal(block: (String) -> R): R = secret.reveal { block(it.decodeToString()) }

    /**
     * For Swift, where [reveal]'s generic result arrives as `Any?`. Kotlin callers use [reveal]. Do not
     * store the result.
     */
    public fun revealed(): String = reveal { it }

    /** A copy of the bytes, which the caller must destroy. */
    public fun toSecret(): Secret = secret.reveal { Secret.of(it) }

    /** [needle] must already be folded. Makes no `String` of the field (ADR-0013 §2). */
    public fun matchesFolded(needle: String): Boolean {
        if (needle.isEmpty()) return true
        return withChars { chars, length ->
            foldForSearchInPlace(chars, length)
            indexOf(chars, length, needle) >= 0
        }
    }

    /** As `String.length` counts it, without making the text (ADR-0013). */
    public val length: Int get() = withChars { _, length -> length }

    /** For looking at the characters without making a `String`. The array is wiped afterwards. */
    internal fun <R> withChars(block: (chars: CharArray, length: Int) -> R): R = secret.reveal { bytes ->
        val chars = CharArray(bytes.size)
        try {
            block(chars, decodeUtf8Into(bytes, chars))
        } finally {
            chars.fill('\u0000')
        }
    }

    public fun destroy(): Unit = secret.destroy()

    /** True for every field of a locked vault (ADR-0013 §3). */
    public val isDestroyed: Boolean get() = secret.isDestroyed

    public override fun toString(): String = if (isEmpty) "SecretText(empty)" else "SecretText(hidden)"

    public override fun equals(other: Any?): Boolean = other is SecretText && secret == other.secret

    public override fun hashCode(): Int = secret.hashCode()

    public companion object {
        public fun of(text: String): SecretText = SecretText(Secret.ofUtf8(text))

        /** Takes ownership of [secret]; the caller must not destroy it afterwards. */
        public fun adopt(secret: Secret): SecretText = SecretText(secret)

        public val Empty: SecretText get() = SecretText(Secret.ofUtf8(""))
    }
}

/**
 * [out] must hold `bytes.size` characters; returns how many were written. A malformed sequence
 * becomes U+FFFD, as in `decodeToString`.
 */
private fun decodeUtf8Into(bytes: ByteArray, out: CharArray): Int {
    var i = 0
    var n = 0
    while (i < bytes.size) {
        val b0 = bytes[i].toInt() and 0xff
        val need: Int
        val min: Int
        var code: Int
        when {
            b0 < 0x80 -> { need = 0; min = 0; code = b0 }
            b0 in 0xc2..0xdf -> { need = 1; min = 0x80; code = b0 and 0x1f }
            b0 in 0xe0..0xef -> { need = 2; min = 0x800; code = b0 and 0x0f }
            b0 in 0xf0..0xf4 -> { need = 3; min = 0x10000; code = b0 and 0x07 }
            else -> { need = -1; min = 0; code = 0 }
        }
        var ok = need >= 0 && i + need < bytes.size
        var k = 1
        while (ok && k <= need) {
            val b = bytes[i + k].toInt() and 0xff
            if (b and 0xc0 != 0x80) ok = false else code = (code shl 6) or (b and 0x3f)
            k++
        }
        if (ok && (code < min || code > 0x10ffff || code in 0xd800..0xdfff)) ok = false
        if (!ok) {
            out[n++] = '\ufffd'
            i++
            continue
        }
        i += need + 1
        if (code >= 0x10000) {
            val v = code - 0x10000
            out[n++] = (0xd800 + (v shr 10)).toChar()
            out[n++] = (0xdc00 + (v and 0x3ff)).toChar()
        } else {
            out[n++] = code.toChar()
        }
    }
    return n
}

/** Looks only at the first [length] characters. */
private fun indexOf(chars: CharArray, length: Int, needle: String): Int {
    val last = length - needle.length
    var start = 0
    while (start <= last) {
        var k = 0
        while (k < needle.length && chars[start + k] == needle[k]) k++
        if (k == needle.length) return start
        start++
    }
    return -1
}

internal object SecretTextSerializer : KSerializer<SecretText> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.passmanager.domain.item.SecretText", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: SecretText) =
        value.reveal(encoder::encodeString)

    override fun deserialize(decoder: Decoder): SecretText =
        SecretText.of(decoder.decodeString())
}
