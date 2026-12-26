package com.passmanager.desktop.safe.data

import java.io.File
import java.io.InputStream

/**
 * The file's bytes, or null when it holds more than [limit]. Its length is asked first, so a file
 * too large is never in memory; one that grew since is read at most one byte past the limit.
 */
internal fun File.readAtMost(limit: Int): ByteArray? {
    if (length() > limit) return null
    return inputStream().use { it.readNBytes(limit + 1) }.takeIf { it.size <= limit }
}

/** Hands at most [limit] bytes to [write], and says whether that was all of them. */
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
