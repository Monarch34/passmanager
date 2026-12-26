package com.passmanager.testing

import kotlin.random.Random

/** Deterministic byte mutator for parser fuzzing. */
public class Mutator(
    seed: Long,
    private val maxSize: Int = 65_536,
) {
    public val random: Random = Random(seed)

    public fun mutate(
        seedInput: ByteArray,
        maxLengthBoundary: Int = 65_535,
        lengthFieldOffsets: IntArray = EmptyOffsets,
    ): ByteArray {
        val steps = 1 + random.nextInt(4)
        var current = seedInput.copyOf()
        repeat(steps) {
            current = applyOne(current, maxLengthBoundary, lengthFieldOffsets)
        }
        return current
    }

    /** Mutates only bytes at or after [preservePrefix], leaving the prefix untouched. */
    public fun mutateAfter(
        seedInput: ByteArray,
        preservePrefix: Int,
        maxLengthBoundary: Int = 65_535,
    ): ByteArray {
        require(preservePrefix in 0..seedInput.size) {
            "invalid prefix $preservePrefix for size ${seedInput.size}"
        }
        val prefix = seedInput.copyOfRange(0, preservePrefix)
        val tail = seedInput.copyOfRange(preservePrefix, seedInput.size)
        val mutatedTail = mutate(tail, maxLengthBoundary = maxLengthBoundary)
        val out = ByteArray(prefix.size + mutatedTail.size)
        prefix.copyInto(out, 0)
        mutatedTail.copyInto(out, prefix.size)
        return out
    }

    /**
     * Swaps one JSON value for something no well-behaved writer produces: a wrong type, a number
     * out of range, a huge string, deep nesting. Byte flips alone mostly break the syntax and
     * never reach what a decoder checks after parsing.
     */
    public fun mutateJson(json: ByteArray): ByteArray {
        val text = json.decodeToString()
        val colons = text.indices.filter { text[it] == ':' }
        if (colons.isEmpty()) return mutate(json, maxLengthBoundary = json.size)
        val start = colons[random.nextInt(colons.size)] + 1
        val end = (start until text.length).firstOrNull { text[it] in ",}]" } ?: text.length
        val value = InterestingJson[random.nextInt(InterestingJson.size)]
        return (text.substring(0, start) + value + text.substring(end)).encodeToByteArray()
    }

    /**
     * Damages a big-endian u32 length followed by JSON, the shape of a vault body. Half the time
     * the length is made to fit again, so the damage reaches the decoder rather than the bounds check.
     */
    public fun mutateLengthPrefixedJson(plain: ByteArray): ByteArray {
        val json = plain.copyOfRange(4, plain.size)
        val changed = if (random.nextBoolean()) mutateJson(json) else mutate(json, maxLengthBoundary = json.size)
        val length = if (random.nextBoolean()) changed.size.toLong() else boundaryValue(changed.size)
        return ByteArray(4) { (length ushr (24 - 8 * it)).toByte() } + changed
    }

    private fun applyOne(
        data: ByteArray,
        maxLengthBoundary: Int,
        lengthFieldOffsets: IntArray,
    ): ByteArray = when (random.nextInt(9)) {
        0 -> flipBit(data)
        1 -> setInterestingByte(data)
        2 -> insertBytes(data)
        3 -> deleteBytes(data)
        4 -> truncate(data)
        5 -> extend(data)
        6 -> duplicateRange(data)
        7 -> writeLength16(data, maxLengthBoundary, lengthFieldOffsets)
        else -> writeLength32(data, maxLengthBoundary, lengthFieldOffsets)
    }

    private fun flipBit(data: ByteArray): ByteArray {
        if (data.isEmpty()) return randomBytes(1)
        val out = data.copyOf()
        val index = random.nextInt(out.size)
        val mask = 1 shl random.nextInt(8)
        out[index] = (out[index].toInt() xor mask).toByte()
        return out
    }

    private fun setInterestingByte(data: ByteArray): ByteArray {
        if (data.isEmpty()) return byteArrayOf(InterestingBytes[random.nextInt(InterestingBytes.size)])
        val out = data.copyOf()
        out[random.nextInt(out.size)] = InterestingBytes[random.nextInt(InterestingBytes.size)]
        return out
    }

    private fun insertBytes(data: ByteArray): ByteArray {
        if (data.size >= maxSize) return truncate(data)
        val count = minOf(1 + random.nextInt(16), maxSize - data.size)
        val at = random.nextInt(data.size + 1)
        val out = ByteArray(data.size + count)
        data.copyInto(out, 0, 0, at)
        for (i in 0 until count) {
            out[at + i] = if (random.nextBoolean()) {
                InterestingBytes[random.nextInt(InterestingBytes.size)]
            } else {
                random.nextInt(256).toByte()
            }
        }
        data.copyInto(out, at + count, at, data.size)
        return out
    }

    private fun deleteBytes(data: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        val at = random.nextInt(data.size)
        val count = 1 + random.nextInt(minOf(16, data.size - at))
        val out = ByteArray(data.size - count)
        data.copyInto(out, 0, 0, at)
        data.copyInto(out, at, at + count, data.size)
        return out
    }

    private fun truncate(data: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        return data.copyOf(random.nextInt(data.size))
    }

    private fun extend(data: ByteArray): ByteArray {
        if (data.size >= maxSize) return data
        val extra = minOf(1 + random.nextInt(64), maxSize - data.size)
        val out = data.copyOf(data.size + extra)
        for (i in data.size until out.size) {
            out[i] = random.nextInt(256).toByte()
        }
        return out
    }

    private fun duplicateRange(data: ByteArray): ByteArray {
        if (data.isEmpty() || data.size >= maxSize) return data
        val start = random.nextInt(data.size)
        val maxLen = minOf(data.size - start, maxSize - data.size, 64)
        if (maxLen <= 0) return data
        val len = 1 + random.nextInt(maxLen)
        val insertAt = random.nextInt(data.size + 1)
        val out = ByteArray(data.size + len)
        data.copyInto(out, 0, 0, insertAt)
        data.copyInto(out, insertAt, start, start + len)
        data.copyInto(out, insertAt + len, insertAt, data.size)
        return out
    }

    private fun writeLength16(
        data: ByteArray,
        maxLengthBoundary: Int,
        lengthFieldOffsets: IntArray,
    ): ByteArray {
        if (data.size < 2) return data
        val out = data.copyOf()
        val offset = pickOffset(out.size - 2, lengthFieldOffsets)
        val value = boundaryValue(maxLengthBoundary).toInt() and 0xFFFF
        out[offset] = (value ushr 8).toByte()
        out[offset + 1] = value.toByte()
        return out
    }

    private fun writeLength32(
        data: ByteArray,
        maxLengthBoundary: Int,
        lengthFieldOffsets: IntArray,
    ): ByteArray {
        if (data.size < 4) return data
        val out = data.copyOf()
        val offset = pickOffset(out.size - 4, lengthFieldOffsets)
        val value = boundaryValue(maxLengthBoundary)
        out[offset] = (value ushr 24).toByte()
        out[offset + 1] = (value ushr 16).toByte()
        out[offset + 2] = (value ushr 8).toByte()
        out[offset + 3] = value.toByte()
        return out
    }

    private fun pickOffset(maxOffset: Int, preferred: IntArray): Int {
        if (preferred.isNotEmpty() && random.nextBoolean()) {
            val candidate = preferred[random.nextInt(preferred.size)]
            if (candidate in 0..maxOffset) return candidate
        }
        return random.nextInt(maxOffset + 1)
    }

    private fun boundaryValue(max: Int): Long {
        val clampedMax = max.toLong().coerceAtLeast(1L)
        return when (random.nextInt(7)) {
            0 -> 0L
            1 -> 1L
            2 -> clampedMax - 1L
            3 -> clampedMax
            4 -> clampedMax + 1L
            5 -> 0xFFFFL
            else -> 0xFFFFFFFFL
        }
    }

    private fun randomBytes(size: Int): ByteArray = ByteArray(size) { random.nextInt(256).toByte() }

    public companion object {
        private val InterestingBytes = byteArrayOf(0x00, 0xFF.toByte(), 0x7F, 0x80.toByte())
        private val EmptyOffsets = IntArray(0)
        private val InterestingJson = listOf(
            "null", "\"\"", "-1", "0", "1.5", "1e309", "true", "[]", "{}",
            "2147483648", "-9223372036854775809", "99999999999999999999999",
            "\"\\u0000\"", "\"\\ud800\"", "\"" + "a".repeat(70_000) + "\"",
            "[".repeat(5_000) + "]".repeat(5_000), "{\"a\":".repeat(2_000) + "1" + "}".repeat(2_000),
        )
        private const val HexDigits = "0123456789abcdef"

        public fun formatHex(bytes: ByteArray, limit: Int = 256): String {
            val shown = minOf(bytes.size, limit)
            return buildString(shown * 2 + 16) {
                for (i in 0 until shown) {
                    val v = bytes[i].toInt() and 0xFF
                    append(HexDigits[v ushr 4])
                    append(HexDigits[v and 0x0F])
                }
                if (bytes.size > limit) {
                    append("...(").append(bytes.size).append(" bytes)")
                }
            }
        }
    }
}
