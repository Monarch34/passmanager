package com.passmanager.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Reading a file the owner picked without trusting it about its size.
 *
 * An attachment (R-ATTACH-01) and an import (R-IMPORT-02) both come from a content provider, which
 * may say how large the file is, say nothing, or say something untrue. The declared size is
 * checked first, so a file announced as too large is never opened; whatever is opened is read
 * at most one byte past the limit, so a provider that lied cannot make this read without end.
 */

/** A picked file's display name and declared size, when its provider gives them. */
internal class Described(val name: String?, val size: Long?)

internal fun ContentResolver.describe(uri: Uri): Described =
    query(uri, null, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
        Described(
            name = if (nameColumn >= 0) cursor.getString(nameColumn) else null,
            size = if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) cursor.getLong(sizeColumn) else null,
        )
    } ?: Described(null, null)

/** At most [limit] bytes, or null when there are more. */
internal fun InputStream.readAtMost(limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    return if (copyAtMost(limit) { bytes, count -> out.write(bytes, 0, count) }) out.toByteArray() else null
}

/**
 * Hands at most [limit] bytes to [write], and says whether that was all of them: one byte past
 * the limit is the sign that it was not, and nothing after it is read.
 */
internal inline fun InputStream.copyAtMost(limit: Int, write: (bytes: ByteArray, count: Int) -> Unit): Boolean {
    val buffer = ByteArray(BoundedReadBuffer)
    try {
        var total = 0L
        while (true) {
            val wanted = minOf(buffer.size.toLong(), limit + 1L - total).toInt()
            val n = read(buffer, 0, wanted)
            if (n < 0) return true
            total += n
            if (total > limit) return false
            write(buffer, n)
        }
    } finally {
        buffer.fill(0)
    }
}

private const val BoundedReadBuffer = 64 * 1024
