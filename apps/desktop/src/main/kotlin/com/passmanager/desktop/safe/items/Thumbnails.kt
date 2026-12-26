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

/** Null when [bytes] are no picture this runtime can draw. */
internal fun imageBitmap(bytes: ByteArray): ImageBitmap? = drawable { decode(bytes)?.toComposeImageBitmap() }

private fun decode(bytes: ByteArray): BufferedImage? = ImageIO.read(ByteArrayInputStream(bytes))

/** Null on any failure: a damaged file throws more than `IOException`, and one that claims to be huge runs out of memory. */
private inline fun <T : Any> drawable(make: () -> T?): T? = try {
    make()
} catch (_: Exception) {
    null
} catch (_: OutOfMemoryError) {
    null
}

/** JPEGs no larger than [VaultSession.MaxThumbnailSize]; null for what is no image or does not fit at the lowest quality. */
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
