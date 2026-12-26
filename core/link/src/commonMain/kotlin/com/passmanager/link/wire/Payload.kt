package com.passmanager.link.wire

import com.passmanager.crypto.Secret
import com.passmanager.domain.item.SecretText
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The plaintext inside a transport frame: one kind byte, then a body.
 *
 * Three kinds and no more. Kind 1 is a [LinkMsg] as JSON. Kind 2 is a [SecretFrame]: a request
 * number and the password's bytes, laid out by hand so that no secret this protocol carries
 * is ever parsed by a JSON library, interned, or a `String` — it is opened straight into a
 * `Secret` that the receiver wipes after the clipboard write. Kind 3 is an [EntryPart]: a
 * request number and the next bytes of a whole entry's fields, which a long note can make
 * longer than one frame.
 */
public sealed interface Payload {
    public class Message(public val message: LinkMsg) : Payload

    /** The caller owns [password] and must destroy it. */
    public class SecretFrame(public val req: Int, public val password: Secret) : Payload

    /** The caller owns [bytes] and must destroy it. */
    public class EntryPart(public val req: Int, public val bytes: Secret) : Payload
}

/** How decoding a payload turned out. Typed, because a peer's bytes are not to be trusted. */
public sealed interface Decoded {
    public class Ok(public val payload: Payload) : Decoded

    /** A JSON message whose `type` this build does not know. Answered with `Error(unsupported)`. */
    public data object Unsupported : Decoded

    /** Not a payload at all. The connection closes. */
    public data object Malformed : Decoded
}

public object PayloadCodec {

    private const val KindMessage: Byte = 1
    private const val KindSecret: Byte = 2
    private const val KindEntryPart: Byte = 3
    private const val ReqEnd = 1 + 4
    private const val FieldHeader = 1 + 4

    /**
     * A JSON body larger than this is not one of ours. A page is capped by the sender at the
     * desktop's `HelloAck.pageBytes` (see [pages]); the largest single entry is about 16 KB.
     */
    public const val MaxJsonBytes: Int = 48 * 1024

    /** Passwords longer than this are not passwords. */
    public const val MaxPasswordBytes: Int = 4096

    /** The most of an entry's fields one frame carries; with its header and tag it fits a frame. */
    public const val MaxEntryPartBytes: Int = 48 * 1024

    /** All of an entry's fields together. The longest note a person types is a small part of this. */
    public const val MaxEntryBytes: Int = 1024 * 1024

    /** Unknown keys are ignored (a newer peer may add one); everything else is strict. */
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
     * Splits [items] into the pages of one listing: at most [maxItems] entries a page, and a
     * page's JSON body at most [maxBytes] unless one entry alone is larger, in which case it
     * goes on a page of its own. Never returns an empty list: no entries is one empty page.
     *
     * A page's body is its envelope (`{"type":"page","seq":…,"last":…,"items":[]}`), each
     * entry as encoded inside it, and a comma between entries. The envelope is measured at its
     * longest, the largest `seq` with `last` false, so the sum never undercounts.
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

    /** The plaintext of a secret frame; the caller seals it. [password] is borrowed. */
    public fun encodeSecret(req: Int, password: Secret): ByteArray {
        require(password.size in 1..MaxPasswordBytes) { "a password is 1..$MaxPasswordBytes bytes" }
        val out = ByteArray(ReqEnd + password.size)
        out[0] = KindSecret
        out.putInt(1, req)
        password.reveal { it.copyInto(out, ReqEnd) }
        return out
    }

    /**
     * [entry]'s fields one after another, each its number, its length and its UTF-8 bytes. Cut
     * into [encodeEntryPart]s to be sent; the caller wipes it. [entry] is borrowed.
     */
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

    /** The plaintext of the frame that carries [body] from [from] to [to]; the caller seals and wipes it. */
    internal fun encodeEntryPart(req: Int, body: ByteArray, from: Int, to: Int): ByteArray {
        val out = ByteArray(ReqEnd + to - from)
        out[0] = KindEntryPart
        out.putInt(1, req)
        body.copyInto(out, ReqEnd, from, to)
        return out
    }

    /**
     * The fields in [body], or null when it is not a run of them: a length that leaves the body,
     * an empty field, or one field twice. [body] is borrowed; the caller owns the result.
     */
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

    /**
     * Decodes a decrypted transport payload. [plaintext] is borrowed and left intact; a
     * secret frame's password is copied out into its own `Secret`.
     */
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
        // A depth check before the parser sees the bytes: a 48 KiB run of `[` is legal JSON
        // that recurses the parser off the stack. Cheap, and the only structure a message
        // of ours needs is three levels deep.
        if (!JsonGuard.depthWithin(body, MaxDepth)) return Decoded.Malformed
        val text = try {
            body.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            return Decoded.Malformed
        }
        return try {
            Decoded.Ok(Payload.Message(json.decodeFromString(LinkMsg.serializer(), text)))
        } catch (error: SerializationException) {
            // An unknown `type` and a malformed document both surface as a serialization
            // failure; the difference matters to the reply, so it is told apart here.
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

/** Structural checks run on JSON before a parser does. */
internal object JsonGuard {

    /** True if bracket nesting never exceeds [limit], ignoring brackets inside strings. */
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

    /**
     * Whether a decode failure was an unknown polymorphic `type`. The library reports it in
     * the exception message and nowhere else; matching on the message is the only handle,
     * and a false negative merely turns `Error(unsupported)` into a closed connection.
     */
    fun hasUnknownType(text: String, error: SerializationException): Boolean {
        val message = error.message ?: return false
        return text.contains("\"type\"") &&
            (message.contains("Polymorphic serializer was not found") || message.contains("Serializer for subclass"))
    }
}
