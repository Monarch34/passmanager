package com.passmanager.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.InputStream

// A content provider may lie about a file's size. The declared one is checked first, and whatever is
// opened is read at most one byte past the limit.

/** Null where the provider does not say. */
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

/** Hands at most [limit] bytes to [write]; false when there were more. */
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
