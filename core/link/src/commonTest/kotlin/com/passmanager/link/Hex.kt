package com.passmanager.link

/** Hex helpers for tests, so vectors are written in the notation their sources use. */
internal fun hex(value: String): ByteArray {
    require(value.length % 2 == 0) { "hex string has an odd length: ${value.length}" }
    return ByteArray(value.length / 2) { i ->
        ((digit(value[2 * i]) shl 4) or digit(value[2 * i + 1])).toByte()
    }
}

internal fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    return buildString(size * 2) {
        for (byte in this@toHex) {
            val value = byte.toInt() and 0xff
            append(digits[value shr 4])
            append(digits[value and 0xf])
        }
    }
}

private fun digit(character: Char): Int = when (character) {
    in '0'..'9' -> character - '0'
    in 'a'..'f' -> character - 'a' + 10
    in 'A'..'F' -> character - 'A' + 10
    else -> throw IllegalArgumentException("'$character' is not a hex digit")
}
