package com.passmanager.items.attachments

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntRect
import com.passmanager.crypto.Secret
import com.passmanager.data.InMemoryPdf
import com.passmanager.vault.Attachment
import com.passmanager.vault.AttachmentKind
import com.passmanager.vault.AttachmentKinds
import java.io.Closeable

/**
 * What the viewer draws for one attachment, made away from the screen.
 *
 * The decrypted bytes never reach the screen: they are borrowed here for the length of the
 * decoding and destroyed straight after. What stays is what is shown — a bitmap, the text, or
 * a PDF in anonymous memory that the viewer closes when it leaves.
 */
internal sealed interface Preview {
    data object Loading : Preview
    class Picture(val image: ImageBitmap) : Preview
    class Words(val text: String, val truncated: Boolean) : Preview

    /** Nothing to draw. [why] is said when it is this application's limit, not something wrong with the file. */
    class Unavailable(val reason: String, val why: String? = null) : Preview

    /**
     * A PDF held in anonymous memory ([InMemoryPdf]). Closing it frees the plaintext, so the
     * viewer closes it when it stops showing it.
     */
    class Document internal constructor(private val pdf: InMemoryPdf) : Preview, PageSource, Closeable {
        override val pageCount: Int get() = pdf.pageCount
        override suspend fun render(index: Int, widthPx: Int): Bitmap? = pdf.render(index, widthPx)
        override suspend fun renderPart(index: Int, pageWidthPx: Int, part: IntRect): Bitmap? =
            pdf.renderPart(index, pageWidthPx, part.left, part.top, part.width, part.height)
        override fun close() = pdf.close()
    }
}

/** What the viewer draws a document's pages from: a PDF, or in a test, anything with pages. */
internal interface PageSource {
    val pageCount: Int

    /** The whole of page [index], [widthPx] wide, in its own proportions. */
    suspend fun render(index: Int, widthPx: Int): Bitmap?

    /** Only [part] of page [index], as it would be if the whole page were drawn [pageWidthPx] wide. */
    suspend fun renderPart(index: Int, pageWidthPx: Int, part: IntRect): Bitmap?
}

/** The preview of the attachment in [secret], which is destroyed before this returns. */
internal fun previewOf(attachment: Attachment, secret: Secret?): Preview {
    if (secret == null) return Preview.Unavailable("This attachment couldn't be opened")
    return try {
        previewFrom(attachment, secret)
    } finally {
        secret.destroy()
    }
}

/**
 * The preview of the attachment in [secret], which stays its owner's. Nothing drawn keeps the
 * array: a picture is decoded out of it, words are copied, a PDF is copied into memory of its
 * own.
 */
internal fun previewFrom(attachment: Attachment, secret: Secret): Preview = secret.reveal { render(attachment, it) }

/** Four megapixels: more than a phone screen resolves, and 16 MB of bitmap at the ceiling. */
private const val MaxPixels = 4 * 1024 * 1024

/** Enough text to read; a five-megabyte log laid out in one composable is not readable. */
private const val MaxCharacters = 256 * 1024

private fun render(attachment: Attachment, bytes: ByteArray): Preview {
    val prefix = bytes.copyOf(minOf(AttachmentKinds.SniffSize, bytes.size))
    return when (AttachmentKinds.of(attachment.mimeType, prefix)) {
        AttachmentKind.Image -> decodeBounded(bytes)?.let { Preview.Picture(it.asImageBitmap()) }
            // A kind this recognises but the platform cannot decode — an SVG, most often,
            // which is an image everywhere except to BitmapFactory.
            ?: Preview.Unavailable(
                "This image can't be shown here",
                why = "It may be damaged, or in a format this phone can't draw.",
            )

        AttachmentKind.Pdf -> InMemoryPdf.open(bytes)?.let { Preview.Document(it) }
            ?: Preview.Unavailable("This PDF couldn't be opened", why = "It may be damaged or need a password.")

        AttachmentKind.Text -> {
            val text = bytes.decodeToString()
            Preview.Words(text.take(MaxCharacters), truncated = text.length > MaxCharacters)
        }

        AttachmentKind.Opaque -> Preview.Unavailable(
            "This file can't be shown here",
            why = "PassManager shows images, PDFs and text, and hands nothing to other apps.",
        )
    }
}

/**
 * Decodes at a bounded size.
 *
 * The dimensions are read first and the decode is sampled down to fit [MaxPixels]. A photo
 * from a recent phone is fifty megapixels, which as a bitmap is two hundred megabytes — quite
 * enough to end the process while looking at a picture of a passport.
 */
private fun decodeBounded(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    val options = BitmapFactory.Options()
    var sample = 1
    while (
        (bounds.outWidth.toLong() / sample) * (bounds.outHeight.toLong() / sample) > MaxPixels
    ) {
        sample *= 2
    }
    options.inSampleSize = sample
    return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull()
}
