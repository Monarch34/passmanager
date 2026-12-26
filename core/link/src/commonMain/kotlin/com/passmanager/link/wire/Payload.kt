package com.passmanager.link.wire

import com.passmanager.crypto.Secret
import com.passmanager.domain.item.SecretText
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The plaintext of a transport frame: a kind byte, then a body.
 *
 * - 1: a [LinkMsg] as JSON.
 * - 2: a [SecretFrame]: request number (4 bytes, big-endian), then the password.
 * - 3: an [EntryPart]: request number, then the next bytes of a whole entry's fields.
 *
 * Kinds 2 and 3 are laid out by hand so that no secret passes through a JSON library or becomes a `String`.
 */
public sealed interface Payload {
    public class Message(public val message: LinkMsg) : Payload

    /** The caller owns [password] and must destroy it. */
    public class SecretFrame(public val req: Int, public val password: Secret) : Payload

    /** The caller owns [bytes] and must destroy it. */
    public class EntryPart(public val req: Int, public val bytes: Secret) : Payload
}

public sealed interface Decoded {
    public class Ok(public val payload: Payload) : Decoded

    /** JSON whose `type` this build does not know. */
    public data object Unsupported : Decoded

    public data object Malformed : Decoded
}

public object PayloadCodec {

    private const val KindMessage: Byte = 1
    private const val KindSecret: Byte = 2
    private const val KindEntryPart: Byte = 3
    private const val ReqEnd = 1 + 4
    private const val FieldHeader = 1 + 4

    /** The most JSON accepted in one message. The largest single entry is about 16 KB. */
    public const val MaxJsonBytes: Int = 48 * 1024

    public const val MaxPasswordBytes: Int = 4096

    /** With its header and tag this still fits a frame. */
    public const val MaxEntryPartBytes: Int = 48 * 1024

    /** All fields of one entry together. */
    public const val MaxEntryBytes: Int = 1024 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "type"
        isLenient = false
        allowStructuredMapKeys = false
        encodeDefaults = false
    }

    public fun encode(message: LinkMsg): ByteArray {
        val body = json.encodeToString(LinkMsg.serializer(), message).encodeToByteArray()
        return ByteArray(1 + body.size).also {
            it[0] = KindMessage
            body.copyInto(it, 1)
        }
    }

    /**
     * Splits [items] into pages of at most [maxItems] entries and [maxBytes] of JSON; an entry larger than that gets a page
     * of its own. No entries give one empty page.
     */
    public fun pages(items: List<Item>, maxItems: Int, maxBytes: Int): List<List<Item>> {
        val envelope = json.encodeToString(LinkMsg.serializer(), LinkMsg.ItemPage(Int.MAX_VALUE, false, emptyList()))
            .encodeToByteArray().size
        val pages = ArrayList<List<Item>>()
        var page = ArrayList<Item>()
        var size = envelope
        for (item in items) {
            val itemSize = json.encodeToString(Item.serializer(), item).encodeToByteArray().size
            if (page.isNotEmpty() && (page.size >= maxItems || size + 1 + itemSize > maxBytes)) {
                pages += page
                page = ArrayList()
                size = envelope
            }
            size += if (page.isEmpty()) itemSize else 1 + itemSize
            page += item
        }
        pages += page
        return pages
    }

    /** [password] is borrowed; the caller wipes the result. */
    public fun encodeSecret(req: Int, password: Secret): ByteArray {
        require(password.size in 1..MaxPasswordBytes) { "a password is 1..$MaxPasswordBytes bytes" }
        val out = ByteArray(ReqEnd + password.size)
        out[0] = KindSecret
        out.putInt(1, req)
        password.reveal { it.copyInto(out, ReqEnd) }
        return out
    }

    /** Each field as its number (1 byte), length (4 bytes, big-endian) and UTF-8. [entry] is borrowed; the caller wipes the result. */
    internal fun encodeEntry(entry: EntryFields): ByteArray {
        val texts = entry.values.map { it.text.toSecret() }
        val out = ByteArray(texts.sumOf { FieldHeader + it.size })
        var at = 0
        entry.values.zip(texts) { value, text ->
            out[at] = value.field.code
            out.putInt(at + 1, text.size)
            text.use { secret -> secret.reveal { it.copyInto(out, at + FieldHeader) } }
            at += FieldHeader + text.size
        }
        return out
    }

    /** The caller wipes the result. */
    internal fun encodeEntryPart(req: Int, body: ByteArray, from: Int, to: Int): ByteArray {
        val out = ByteArray(ReqEnd + to - from)
        out[0] = KindEntryPart
        out.putInt(1, req)
        body.copyInto(out, ReqEnd, from, to)
        return out
    }

    /** Null for a bad length, an empty field or a repeated one. [body] is borrowed; the caller owns the result. */
    internal fun decodeEntry(body: Secret): List<EntryFields.Value>? = body.reveal { bytes ->
        val values = ArrayList<EntryFields.Value>()
        var at = 0
        while (at < bytes.size) {
            val length = if (bytes.size - at > FieldHeader) bytes.intAt(at + 1) else 0
            val field = EntryField.of(bytes[at])
            val from = at + FieldHeader
            if (length !in 1..bytes.size - from || (field != null && values.any { it.field == field })) {
                values.forEach { it.text.destroy() }
                return@reveal null
            }
            if (field != null) values += EntryFields.Value(field, SecretText.adopt(Secret.adopt(bytes.copyOfRange(from, from + length))))
            at = from + length
        }
        values
    }

    /** [plaintext] is borrowed; a secret in the result is a copy. */
    public fun decode(plaintext: Secret): Decoded = plaintext.reveal { bytes ->
        if (bytes.isEmpty()) return@reveal Decoded.Malformed
        when (bytes[0]) {
            KindMessage -> decodeMessage(bytes)
            KindSecret -> decodeSecret(bytes)
            KindEntryPart -> decodeEntryPart(bytes)
            else -> Decoded.Malformed
        }
    }

    private fun decodeMessage(bytes: ByteArray): Decoded {
        val body = bytes.copyOfRange(1, bytes.size)
        if (body.isEmpty() || body.size > MaxJsonBytes) return Decoded.Malformed
        // Before the parser: deeply nested JSON overflows its stack.
        if (!JsonGuard.depthWithin(body, MaxDepth)) return Decoded.Malformed
        val text = try {
            body.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            return Decoded.Malformed
        }
        return try {
            Decoded.Ok(Payload.Message(json.decodeFromString(LinkMsg.serializer(), text)))
        } catch (error: SerializationException) {
            if (JsonGuard.hasUnknownType(text, error)) Decoded.Unsupported else Decoded.Malformed
        } catch (_: IllegalArgumentException) {
            Decoded.Malformed
        } catch (_: IndexOutOfBoundsException) {
            Decoded.Malformed
        }
    }

    private fun decodeSecret(bytes: ByteArray): Decoded {
        if (bytes.size - ReqEnd !in 1..MaxPasswordBytes) return Decoded.Malformed
        return Decoded.Ok(Payload.SecretFrame(bytes.intAt(1), Secret.adopt(bytes.copyOfRange(ReqEnd, bytes.size))))
    }

    private fun decodeEntryPart(bytes: ByteArray): Decoded {
        if (bytes.size - ReqEnd !in 1..MaxEntryPartBytes) return Decoded.Malformed
        return Decoded.Ok(Payload.EntryPart(bytes.intAt(1), Secret.adopt(bytes.copyOfRange(ReqEnd, bytes.size))))
    }

    private fun ByteArray.putInt(at: Int, value: Int) {
        for (i in 0..3) this[at + i] = (value ushr (24 - 8 * i)).toByte()
    }

    private fun ByteArray.intAt(at: Int): Int = (0..3).fold(0) { value, i -> (value shl 8) or (this[at + i].toInt() and 0xff) }

    private const val MaxDepth = 8
}

internal object JsonGuard {

    /** Brackets inside strings are not counted. */
    fun depthWithin(bytes: ByteArray, limit: Int): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        for (b in bytes) {
            val c = b.toInt().toChar()
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '[', '{' -> if (++depth > limit) return false
                ']', '}' -> depth--
            }
        }
        return true
    }

    /** The library says so only in the message text. If its wording changes, `Unsupported` becomes `Malformed`. */
    fun hasUnknownType(text: String, error: SerializationException): Boolean {
        val message = error.message ?: return false
        return text.contains("\"type\"") &&
            (message.contains("Polymorphic serializer was not found") || message.contains("Serializer for subclass"))
    }
}
