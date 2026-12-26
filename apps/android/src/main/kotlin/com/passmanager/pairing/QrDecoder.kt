package com.passmanager.pairing

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Finds the QR code in one grey picture and reads its text, offline, with ZXing. Never throws: the picture
 * is untrusted, ZXing's detectors sometimes throw unchecked exceptions, and one on the analysis thread would
 * end the application. Nothing of a frame is kept after the call.
 */
object QrDecoder {

    /** Larger than any camera's analysis stream. The binarizer allocates in proportion. */
    private const val MaxEdge = 4096

    /**
     * UTF-8, because the QR's text is hashed into the handshake: a desktop's name has to come back as it was
     * encoded, not as ZXing guesses. No `TRY_HARDER`: it costs time on every frame for codes too small to read.
     */
    private val Hints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )

    /**
     * Null when no code decodes, and for numbers that cannot describe a picture.
     *
     * [luminance] has one byte per pixel. [rowStride] is the bytes from one row to the next, often more than
     * [width]; the last row may end at its pixels, so the plane is `rowStride * (height - 1) + width` bytes.
     *
     * Read again inverted, for a display that shows the code light on dark.
     */
    fun decode(luminance: ByteArray, width: Int, height: Int, rowStride: Int = width): String? {
        if (width !in 1..MaxEdge || height !in 1..MaxEdge || rowStride < width) return null
        // In Long: as an Int the product could wrap round to a small number and pass the check.
        val needed = rowStride.toLong() * (height - 1) + width
        if (luminance.size < needed) return null

        val pixels =
            if (rowStride == width) luminance else packed(luminance, width, height, rowStride)
        val source = PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false)
        val reader = QRCodeReader()
        return reader.read(source) ?: reader.read(source.invert())
    }

    private fun QRCodeReader.read(source: LuminanceSource): String? = try {
        decode(BinaryBitmap(HybridBinarizer(source)), Hints).text
    } catch (_: ReaderException) {
        // Nothing found: the ordinary outcome.
        null
    } catch (_: RuntimeException) {
        // The detector tripped over the picture.
        null
    } finally {
        reset()
    }

    /** The rows without their padding. */
    private fun packed(padded: ByteArray, width: Int, height: Int, rowStride: Int): ByteArray {
        val pixels = ByteArray(width * height)
        for (y in 0 until height) {
            padded.copyInto(pixels, y * width, y * rowStride, y * rowStride + width)
        }
        return pixels
    }
}
