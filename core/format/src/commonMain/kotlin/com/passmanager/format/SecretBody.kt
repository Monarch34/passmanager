package com.passmanager.format

import com.passmanager.crypto.Secret
import com.passmanager.crypto.random.secureRandomBytes
import com.passmanager.crypto.wipe
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.item.mapSecretFields
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.JsonObject

/**
 * Reads and writes the vault body without making a `String` of any secret (ADR-0013 §1).
 *
 * kotlinx-serialization works on text, which cannot be erased. So on reading, a scanner lifts each
 * secret's bytes into a [Secret] and leaves a random token for kotlinx to parse; the tokens are
 * then swapped back. Writing does the same in reverse, into a buffer sized once. The bytes are the
 * ones kotlinx would write.
 *
 * Which fields are secret comes from the item model ([secretKeys]). A test fails if a secret and a
 * plain field share a name.
 */
internal object SecretBody {

    private const val SecretTextName = "com.passmanager.domain.item.SecretText"

    val secretKeys: Set<String> by lazy { itemMemberNames().first }

    /** For the test that no name is in both. */
    val plainKeys: Set<String> by lazy { itemMemberNames().second }

    @OptIn(ExperimentalSerializationApi::class)
    private fun itemMemberNames(): Pair<Set<String>, Set<String>> {
        val secret = HashSet<String>()
        val plain = HashSet<String>()
        fun walk(descriptor: SerialDescriptor) {
            for (i in 0 until descriptor.elementsCount) {
                val element = descriptor.getElementDescriptor(i)
                val isSecret = element.serialName == SecretTextName ||
                    (element.kind == StructureKind.LIST && element.getElementDescriptor(0).serialName == SecretTextName)
                (if (isSecret) secret else plain) += descriptor.getElementName(i)
            }
        }
        walk(VaultItem.serializer().descriptor)
        // A sealed descriptor is `type` and `value`; `value` has one element per subclass.
        val subclasses = ItemPayload.serializer().descriptor.getElementDescriptor(1)
        for (i in 0 until subclasses.elementsCount) walk(subclasses.getElementDescriptor(i))
        plain += "type"
        return secret to plain
    }

    /**
     * Throws [IllegalArgumentException] or a serialization exception for a body that is not one; the
     * secrets already lifted are then destroyed.
     */
    fun decode(plain: ByteArray, from: Int, to: Int): VaultBodyCodec.Decoded {
        val secrets = HashMap<String, Secret>()
        try {
            val text = Scanner(plain, from, to, secrets).run()
            val decoded = VaultBodyCodec.decode(text)
            val items = decoded.body.items.map { item ->
                item.copy(payload = item.payload.mapSecretFields { field -> restore(field, secrets) })
            }
            return VaultBodyCodec.Decoded(decoded.body.copy(items = items), decoded.preserved)
        } finally {
            // Only secrets under a member the item model does not read are left here.
            for (left in secrets.values) left.destroy()
        }
    }

    /** A field without a token is a default and stays as it is. */
    private fun restore(field: SecretText, secrets: HashMap<String, Secret>): SecretText {
        if (field.isEmpty) return field
        val secret = secrets.remove(field.revealed()) ?: return field
        return SecretText.adopt(secret)
    }

    private class Frame(val isObject: Boolean, val secretList: Boolean) {
        var expectKey = isObject
        var key: String? = null
        var keyIsSecret = false
    }

    private class Scanner(
        private val input: ByteArray,
        private val from: Int,
        private val to: Int,
        private val secrets: HashMap<String, Secret>,
    ) {
        private var out = ByteArray(to - from)
        private var size = 0
        private val stack = ArrayList<Frame>()
        private var items: Frame? = null

        fun run(): String {
            var i = from
            while (i < to) {
                when (val c = input[i].toInt().toChar()) {
                    '"' -> i = string(i)
                    '{', '[' -> {
                        require(stack.size < MaxDepth) { "the vault body nests deeper than $MaxDepth" }
                        val parent = stack.lastOrNull()
                        val frame = Frame(
                            isObject = c == '{',
                            secretList = c == '[' && items != null && parent?.isObject == true && parent.keyIsSecret,
                        )
                        if (c == '[' && stack.size == 1 && parent?.key == "items") items = frame
                        stack += frame
                        put(input[i]); i++
                    }
                    '}', ']' -> {
                        require(stack.isNotEmpty() && stack.last().isObject == (c == '}')) { "unbalanced vault body" }
                        if (stack.removeAt(stack.lastIndex) === items) items = null
                        put(input[i]); i++
                    }
                    ',' -> {
                        stack.lastOrNull()?.let { if (it.isObject) it.expectKey = true }
                        put(input[i]); i++
                    }
                    else -> { put(input[i]); i++ }
                }
            }
            require(stack.isEmpty()) { "the vault body ends inside a structure" }
            // Only tokens stand where secrets were: this text holds none.
            return out.decodeToString(0, size)
        }

        /** [start] is the opening quote; returns the index after the closing one. */
        private fun string(start: Int): Int {
            var k = start + 1
            while (k < to && input[k] != Quote) k += if (input[k] == Backslash) 2 else 1
            require(k < to) { "a string in the vault body does not end" }
            val end = k + 1
            val top = stack.lastOrNull()
            if (top != null && top.isObject && top.expectKey) {
                val key = unescape(input, start + 1, k).let { bytes -> bytes.decodeToString().also { bytes.wipe() } }
                top.key = key
                top.keyIsSecret = items != null && key in secretKeys
                top.expectKey = false
                copy(start, end)
                return end
            }
            val secret = items != null && top != null &&
                ((top.isObject && top.keyIsSecret) || (!top.isObject && top.secretList))
            if (!secret) {
                copy(start, end)
                return end
            }
            val token = newToken()
            secrets[token] = Secret.adopt(unescape(input, start + 1, k))
            put(Quote)
            for (ch in token) put(ch.code.toByte())
            put(Quote)
            return end
        }

        private fun copy(start: Int, end: Int) {
            for (k in start until end) put(input[k])
        }

        private fun put(b: Byte) {
            if (size == out.size) out = out.copyOf(maxOf(16, out.size * 2))
            out[size++] = b
        }
    }

    /** Unescapes to UTF-8 in an array of exactly its length, and wipes the working array. */
    private fun unescape(input: ByteArray, from: Int, to: Int): ByteArray {
        val work = ByteArray(to - from)
        var n = 0
        try {
            var i = from
            while (i < to) {
                val b = input[i]
                if (b != Backslash) {
                    work[n++] = b
                    i++
                    continue
                }
                require(i + 1 < to) { "a string in the vault body ends in an escape" }
                when (input[i + 1].toInt().toChar()) {
                    '"' -> work[n++] = Quote
                    '\\' -> work[n++] = Backslash
                    '/' -> work[n++] = '/'.code.toByte()
                    'b' -> work[n++] = 0x08
                    'f' -> work[n++] = 0x0c
                    'n' -> work[n++] = 0x0a
                    'r' -> work[n++] = 0x0d
                    't' -> work[n++] = 0x09
                    'u' -> {
                        var code = hex4(input, i + 2, to)
                        i += 6
                        if (code in 0xd800..0xdbff && i + 1 < to && input[i] == Backslash && input[i + 1] == 'u'.code.toByte()) {
                            val low = hex4(input, i + 2, to)
                            if (low in 0xdc00..0xdfff) {
                                code = 0x10000 + ((code - 0xd800) shl 10) + (low - 0xdc00)
                                i += 6
                            }
                        }
                        // A lone surrogate reads as the replacement character.
                        if (code in 0xd800..0xdfff) code = 0xfffd
                        n = putUtf8(work, n, code)
                        continue
                    }
                    else -> throw IllegalArgumentException("an unknown escape in the vault body")
                }
                i += 2
            }
            return work.copyOf(n)
        } finally {
            work.wipe()
        }
    }

    private fun hex4(input: ByteArray, at: Int, to: Int): Int {
        require(at + 4 <= to) { "a short \\u escape in the vault body" }
        var v = 0
        for (k in at until at + 4) {
            val d = when (val c = input[k].toInt().toChar()) {
                in '0'..'9' -> c - '0'
                in 'a'..'f' -> c - 'a' + 10
                in 'A'..'F' -> c - 'A' + 10
                else -> throw IllegalArgumentException("a bad \\u escape in the vault body")
            }
            v = (v shl 4) or d
        }
        return v
    }

    private fun putUtf8(out: ByteArray, at: Int, code: Int): Int {
        var n = at
        when {
            code < 0x80 -> out[n++] = code.toByte()
            code < 0x800 -> {
                out[n++] = (0xc0 or (code shr 6)).toByte()
                out[n++] = (0x80 or (code and 0x3f)).toByte()
            }
            code < 0x10000 -> {
                out[n++] = (0xe0 or (code shr 12)).toByte()
                out[n++] = (0x80 or ((code shr 6) and 0x3f)).toByte()
                out[n++] = (0x80 or (code and 0x3f)).toByte()
            }
            else -> {
                out[n++] = (0xf0 or (code shr 18)).toByte()
                out[n++] = (0x80 or ((code shr 12) and 0x3f)).toByte()
                out[n++] = (0x80 or ((code shr 6) and 0x3f)).toByte()
                out[n++] = (0x80 or (code and 0x3f)).toByte()
            }
        }
        return n
    }

    /**
     * `u32 length || UTF-8 JSON || zeros`, in one array the returned [Secret] owns.
     *
     * The zeros fill it to a whole number of [Step]s: anyone can read the sealed file's size, and this
     * way most edits leave it unchanged (R-VAULT-18).
     */
    fun encode(body: VaultBody, preserved: JsonObject): Secret {
        val secrets = HashMap<String, SecretText>()
        val items = body.items.map { item ->
            item.copy(
                payload = item.payload.mapSecretFields { field ->
                    // kotlinx leaves out an empty field, so it gets no token.
                    if (field.isEmpty) return@mapSecretFields field
                    val token = newToken()
                    secrets[token] = field
                    SecretText.of(token)
                },
            )
        }
        // Tokens only: this text holds no secret.
        val text = VaultBodyCodec.encode(body.copy(items = items), preserved).encodeToByteArray()

        val at = ArrayList<Int>()
        val fields = ArrayList<SecretText>()
        var i = 0
        while (i < text.size) {
            if (text[i] != Quote) { i++; continue }
            val token = tokenAt(text, i)
            val field = token?.let { secrets.remove(it) }
            if (field != null) {
                at += i
                fields += field
                i += TokenLength + 2
                continue
            }
            // An ordinary string: step over it whole, escapes included.
            var k = i + 1
            while (k < text.size && text[k] != Quote) k += if (text[k] == Backslash) 2 else 1
            i = k + 1
        }
        check(secrets.isEmpty()) { "a secret field did not reach the vault body" }

        val lengths = IntArray(fields.size) { fields[it].escapedLength() }
        val length = text.size + lengths.sum() - fields.size * TokenLength
        val out = ByteArray((4 + length + Step - 1) / Step * Step)
        out.putU32(0, length.toLong())
        var o = 4
        var t = 0
        for ((index, start) in at.withIndex()) {
            text.copyInto(out, o, t, start + 1)
            o += start + 1 - t
            o = fields[index].writeEscaped(out, o)
            t = start + 1 + TokenLength
        }
        text.copyInto(out, o, t, text.size)
        return Secret.adopt(out)
    }

    /** Null when the string opening at [at] is not a token. */
    private fun tokenAt(text: ByteArray, at: Int): String? {
        val close = at + 1 + TokenLength
        if (close >= text.size || text[close] != Quote) return null
        for (k in at + 1 until close) {
            val c = text[k].toInt().toChar()
            if (c !in '0'..'9' && c !in 'a'..'f') return null
        }
        return text.decodeToString(at + 1, close)
    }

    private fun SecretText.escapedLength(): Int = toSecret().use { secret ->
        secret.reveal { bytes -> bytes.sumOf { escaped(it)?.length ?: 1 } }
    }

    private fun SecretText.writeEscaped(out: ByteArray, at: Int): Int = toSecret().use { secret ->
        secret.reveal { bytes ->
            var o = at
            for (b in bytes) {
                val escape = escaped(b)
                if (escape == null) {
                    out[o++] = b
                } else {
                    for (ch in escape) out[o++] = ch.code.toByte()
                }
            }
            o
        }
    }

    /** kotlinx-serialization's escape for [b], or null when it writes the byte as it is. */
    private fun escaped(b: Byte): String? {
        val c = b.toInt() and 0xff
        return when {
            c == '"'.code -> "\\\""
            c == '\\'.code -> "\\\\"
            c == 0x08 -> "\\b"
            c == 0x09 -> "\\t"
            c == 0x0a -> "\\n"
            c == 0x0c -> "\\f"
            c == 0x0d -> "\\r"
            c < 0x20 -> "\\u00" + HexDigits[c shr 4] + HexDigits[c and 0xf]
            else -> null
        }
    }

    private fun newToken(): String = secureRandomBytes(TokenLength / 2).joinToString("") {
        val v = it.toInt() and 0xff
        "${HexDigits[v shr 4]}${HexDigits[v and 0xf]}"
    }

    /** The same as [VaultBodyCodec]'s. */
    private const val MaxDepth = 32
    private const val TokenLength = 32
    private const val HexDigits = "0123456789abcdef"
    private const val Quote: Byte = 0x22
    private const val Backslash: Byte = 0x5c

    private const val Step = 64 * 1024
}
