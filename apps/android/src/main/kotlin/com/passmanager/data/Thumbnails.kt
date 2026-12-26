package com.passmanager.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import com.passmanager.vault.VaultSession
import java.io.ByteArrayOutputStream

/** A small picture of an attachment for the row that lists it, kept in the attachment's own sealed header. */
object Thumbnails {

    /** In pixels. */
    private const val MaxEdge = 192

    /** Low, to stay under [VaultSession.MaxThumbnailSize]. */
    private const val Quality = 55

    /** Null when the bytes are not an image, or when no small enough version could be made. */
    fun of(bytes: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options()
        var sample = 1
        // So that a large photograph is never decoded in full.
        while (
            (bounds.outWidth / sample) > MaxEdge * 2 && (bounds.outHeight / sample) > MaxEdge * 2
        ) {
            sample *= 2
        }
        options.inSampleSize = sample

        val decoded = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull() ?: return null

        val scale = MaxEdge.toFloat() / maxOf(decoded.width, decoded.height)
        val scaled = if (scale >= 1f) decoded else decoded.scale(
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
        )

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, Quality, out)
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()

        return out.toByteArray().takeIf { it.size <= VaultSession.MaxThumbnailSize }
    }
}
