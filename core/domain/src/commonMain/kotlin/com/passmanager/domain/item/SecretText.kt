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
 * A field of an item that is the thing an attacker came for: a password, a card number, a
 * security code.
 *
 * The distinction between this and an ordinary `String` field is the whole point. A vault
 * item's title, its website and its notes are not what a breach is about; its password is.
 * Marking that difference in the type means the compiler knows which fields must not be
 * printed, and that a decrypted vault sitting in memory for the duration of a session holds
 * its passwords in something that can be erased.
 *
 * Version 1 stored every field as a `String` and said so honestly in a comment — "JVM
 * String is immutable and cannot be zeroed. Minimize retention in ViewModels" — which is a
 * rule a person has to remember at every call site. This is the same rule expressed as a
 * type.
 *
 * ### What still becomes text
 *
 * Only what the owner reveals or copies: a text field, the clipboard and the screen take a
 * `String`, and that copy lives until the collector frees it. The vault body is read and
 * written from bytes (ADR-0013), so loading and saving make no `String` of a secret, and
 * [matchesFolded] searches one without making one.
 */
@Serializable(with = SecretTextSerializer::class)
public class SecretText private constructor(private val secret: Secret) {

    /** True for an absent field, so callers can skip an empty password without revealing it. */
    public val isEmpty: Boolean get() = secret.size == 0

    /**
     * Runs [block] with the field's text.
     *
     * A `String` is unavoidable here — it is what a text field, a clipboard and an autofill
     * response all take — but it is created at the moment of use and not held by this
     * object, which is the difference that matters.
     */
    public fun <R> reveal(block: (String) -> R): R = secret.reveal { block(it.decodeToString()) }

    /**
     * The text, for the instant it is displayed or copied.
     *
     * [reveal] is the better shape and the one Kotlin callers should use, because the value
     * cannot outlive the block. This exists because Swift cannot use it: a generic return
     * crosses the Objective-C bridge as `Any?`, so every call site would be a cast. The
     * result must not be stored — assign it to a view and let it go.
     */
    public fun revealed(): String = reveal { it }

    /**
     * A copy of the field's bytes, which the caller owns and must destroy.
     *
     * For the one consumer that takes bytes rather than text: the desktop link seals a password
     * into a frame, and going through [reveal] would make a `String` of it first — a copy
     * nothing can erase, made for a value that never needed to be text on this device.
     */
    public fun toSecret(): Secret = secret.reveal { Secret.of(it) }

    /**
     * True if [needle], already folded for search, occurs in this field folded the same way.
     *
     * The field is decoded into a `CharArray` that is wiped before this returns, so a search
     * that looks in every password of the vault leaves none of them behind as text (ADR-0013
     * §2). Only the needle, which the owner typed, is a `String`.
     */
    public fun matchesFolded(needle: String): Boolean {
        if (needle.isEmpty()) return true
        return withChars { chars, length ->
            foldForSearchInPlace(chars, length)
            indexOf(chars, length, needle) >= 0
        }
    }

    /**
     * How many characters the text has, as `String.length` counts them, worked out from the
     * bytes: for a mask as long as the value, without the value (ADR-0013).
     */
    public val length: Int get() = withChars { _, length -> length }

    /**
     * Runs [block] with the field decoded into a `CharArray` and its length; the array is
     * wiped before this returns. For code that must look at the characters of a secret
     * without making a `String` of it.
     */
    internal fun <R> withChars(block: (chars: CharArray, length: Int) -> R): R = secret.reveal { bytes ->
        val chars = CharArray(bytes.size)
        try {
            block(chars, decodeUtf8Into(bytes, chars))
        } finally {
            chars.fill('\u0000')
        }
    }

    public fun destroy(): Unit = secret.destroy()

    /** Whether [destroy] has run: a locked vault's fields are destroyed (ADR-0013 §3). */
    public val isDestroyed: Boolean get() = secret.isDestroyed

    /** Never the contents. This is the property that survives a careless log statement. */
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
 * UTF-8 [bytes] into UTF-16 [out], which holds at least `bytes.size` characters; returns how
 * many were written. A malformed sequence becomes U+FFFD, as `decodeToString` makes it.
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

/** Where [needle] first occurs in the first [length] characters of [chars], or -1. */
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
