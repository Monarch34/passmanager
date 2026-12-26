package com.passmanager.desktop.safe.data

import java.io.File
import java.io.InputStream

/** Null when the file holds more than [limit]. A file that grows meanwhile is read at most one byte past it. */
internal fun File.readAtMost(limit: Int): ByteArray? {
    if (length() > limit) return null
    return inputStream().use { it.readNBytes(limit + 1) }.takeIf { it.size <= limit }
}

/** False when there was more than [limit]. */
internal inline fun InputStream.copyAtMost(limit: Int, write: (bytes: ByteArray, count: Int) -> Unit): Boolean {
    val buffer = ByteArray(CopyBuffer)
    var total = 0L
    while (true) {
        val n = read(buffer)
        if (n < 0) return true
        total += n
        if (total > limit) return false
        write(buffer, n)
    }
}

private const val CopyBuffer = 64 * 1024
