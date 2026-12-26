package com.passmanager.desktop.safe.items

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.passmanager.vault.VaultSession
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.ImageWriter

/** The picture in [bytes], ready to draw, or null when they are none this runtime can draw. */
internal fun imageBitmap(bytes: ByteArray): ImageBitmap? = drawable { decode(bytes)?.toComposeImageBitmap() }

private fun decode(bytes: ByteArray): BufferedImage? = ImageIO.read(ByteArrayInputStream(bytes))

/**
 * What [make] makes of a picture, or null when it can't. A damaged file makes its readers fail in
 * more ways than an `IOException`, and one that says it is enormous asks for more memory than
 * there is; all of them mean the same thing here.
 */
private inline fun <T : Any> drawable(make: () -> T?): T? = try {
    make()
} catch (_: Exception) {
    null
} catch (_: OutOfMemoryError) {
    null
}

/**
 * A small preview of an image attachment, made once at the moment of attaching.
 *
 * Made before the bytes are sealed away, because afterwards drawing a row would mean
 * decrypting the whole attachment again. Bounded by [VaultSession.MaxThumbnailSize]: the
 * quality steps down until the JPEG fits, and a picture that will not fit at the lowest step
 * gets no thumbnail rather than a row that costs kilobytes to draw.
 *
 * Only images. A PDF's first page would need a renderer this application does not ship, and
 * anything else has no picture to take.
 */
object Thumbnails {

    private const val Edge = 96

    fun of(bytes: ByteArray): ByteArray? = drawable { decode(bytes)?.let(::preview) }

    private fun preview(image: BufferedImage): ByteArray? {
        val scale = Edge.toDouble() / maxOf(image.width, image.height)
        val width = (image.width * scale).toInt().coerceAtLeast(1)
        val height = (image.height * scale).toInt().coerceAtLeast(1)

        val small = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        small.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            color = java.awt.Color.WHITE
            fillRect(0, 0, width, height)
            drawImage(image, 0, 0, width, height, null)
            dispose()
        }

        for (quality in floatArrayOf(0.8f, 0.6f, 0.4f, 0.25f)) {
            val encoded = jpeg(small, quality)
            if (encoded.size <= VaultSession.MaxThumbnailSize) return encoded
        }
        return null
    }

    private fun jpeg(image: BufferedImage, quality: Float): ByteArray {
        val writer: ImageWriter = ImageIO.getImageWritersByFormatName("jpeg").next()
        val out = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            val params = writer.defaultWriteParam.apply {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = quality
            }
            writer.write(null, IIOImage(image, null, null), params)
        }
        writer.dispose()
        return out.toByteArray()
    }
}
