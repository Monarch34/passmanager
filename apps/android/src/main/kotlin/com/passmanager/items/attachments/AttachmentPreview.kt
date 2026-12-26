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

/** Made off the main thread. The decrypted bytes never reach the screen, only what is decoded from them. */
internal sealed interface Preview {
    data object Loading : Preview
    class Picture(val image: ImageBitmap) : Preview
    class Words(val text: String, val truncated: Boolean) : Preview

    /** [why] says more about [reason], where there is more to say. */
    class Unavailable(val reason: String, val why: String? = null) : Preview

    /** Holds the plaintext in anonymous memory until it is closed. */
    class Document internal constructor(private val pdf: InMemoryPdf) : Preview, PageSource, Closeable {
        override val pageCount: Int get() = pdf.pageCount
        override suspend fun render(index: Int, widthPx: Int): Bitmap? = pdf.render(index, widthPx)
        override suspend fun renderPart(index: Int, pageWidthPx: Int, part: IntRect): Bitmap? =
            pdf.renderPart(index, pageWidthPx, part.left, part.top, part.width, part.height)
        override fun close() = pdf.close()
    }
}

/** A PDF, or in a test, anything with pages. */
internal interface PageSource {
    val pageCount: Int

    /** The whole of page [index], [widthPx] wide, in its own proportions. */
    suspend fun render(index: Int, widthPx: Int): Bitmap?

    /** Only [part] of page [index], as it would be if the whole page were drawn [pageWidthPx] wide. */
    suspend fun renderPart(index: Int, pageWidthPx: Int, part: IntRect): Bitmap?
}

/** [secret] is destroyed before this returns. */
internal fun previewOf(attachment: Attachment, secret: Secret?): Preview {
    if (secret == null) return Preview.Unavailable("This attachment couldn't be opened")
    return try {
        previewFrom(attachment, secret)
    } finally {
        secret.destroy()
    }
}

/** [secret] stays its owner's: nothing drawn keeps its array. */
internal fun previewFrom(attachment: Attachment, secret: Secret): Preview = secret.reveal { render(attachment, it) }

/** More than a phone screen resolves, and 16 MB of bitmap. */
private const val MaxPixels = 4 * 1024 * 1024

/** One composable lays all of it out. */
private const val MaxCharacters = 256 * 1024

private fun render(attachment: Attachment, bytes: ByteArray): Preview {
    val prefix = bytes.copyOf(minOf(AttachmentKinds.SniffSize, bytes.size))
    return when (AttachmentKinds.of(attachment.mimeType, prefix)) {
        AttachmentKind.Image -> decodeBounded(bytes)?.let { Preview.Picture(it.asImageBitmap()) }
            // Most often an SVG, which BitmapFactory does not decode.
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

/** Sampled down to [MaxPixels]: a photo of fifty megapixels would be a bitmap of 200 MB. */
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
