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
 * Finds the QR code in one grey picture and reads its text, offline.
 *
 * This is all the image understanding the application has, and it is ZXing's `core`: pure
 * Java, no network, no model to download, no Play services — a decoder a reader of this
 * repository can audit, which is the reason ADR-0001 gives for not using ML Kit. It knows
 * nothing about what a pairing QR contains. It hands back text, and `LinkQr.parse` decides
 * whether that text is one of ours.
 *
 * ### Why a byte array and not a camera frame
 *
 * The input is a luminance plane: one byte of brightness per pixel, which is what plane 0 of
 * a camera's YUV frame already is. Taking the bytes rather than an `ImageProxy` keeps Android
 * out of this file, so the tests draw a QR with ZXing's own writer — the one the desktop
 * draws its QR with — and prove the decoder on the build machine, with no camera and no
 * device. No `Bitmap` is ever made: colour is of no use to a QR reader, and a bitmap would be
 * a second copy of the frame in a form that is easy to keep by accident.
 *
 * ### It never throws
 *
 * ZXing reports "no code in this picture" by throwing, and that is the outcome for nearly
 * every frame a camera produces. Beyond those checked exceptions, its detectors have at times
 * thrown unchecked ones — an index out of range, an illegal argument — on pictures that were
 * unlucky or built to be so. Whatever is in front of the lens is untrusted input, this runs on
 * a thread where an uncaught exception takes the application down, and "nothing in this
 * frame" is the right answer in every one of those cases, so they all become null. Errors are
 * not caught: running out of memory is not a property of the picture.
 *
 * ### Nothing is kept
 *
 * A reader, a source and a binarizer are made for each call and dropped at the end of it. No
 * part of one frame is reachable when the next arrives, and two threads calling at once
 * cannot disturb each other. The price is a handful of small objects per frame, next to the
 * buffers the size of the picture that ZXing allocates anyway.
 */
object QrDecoder {

    /**
     * Larger than any analysis stream a camera offers. A caller passing more than this has
     * its numbers wrong, and the binarizer allocates in proportion to them.
     */
    private const val MaxEdge = 4096

    /**
     * QR codes only, read as UTF-8.
     *
     * The character set matters more than it looks. The text of a pairing QR is hashed into
     * the handshake byte for byte, so a desktop name with a letter outside Latin-1 has to come
     * back as the string the desktop encoded, not as ZXing's guess at what the bytes might
     * be. `POSSIBLE_FORMATS` is what a multi-format reader would consult; the reader below
     * reads nothing but QR by construction, and the hint says so for whoever swaps it.
     *
     * `TRY_HARDER` is deliberately absent. For a QR code all it does is search more rows for
     * the corner marks, on every frame, to find codes too small in the picture to decode
     * reliably anyway. Moving the phone closer is cheaper.
     */
    private val Hints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )

    /**
     * The text of the QR code in this luminance plane, or null if there is none that decodes.
     *
     * [rowStride] is the distance in bytes from the start of one row to the start of the
     * next. A camera pads its rows to whatever its hardware prefers, so it is often larger
     * than [width], and the last row is allowed to stop where its pixels do: the plane needs
     * `rowStride * (height - 1) + width` bytes, not `rowStride * height`.
     *
     * Numbers that cannot describe a picture — a side that is not positive or is beyond
     * [MaxEdge], a stride shorter than a row, an array shorter than the plane — give null as
     * well. They come from a camera driver, and an exception on the analysis thread is a
     * crash; a frame that is skipped is not.
     *
     * Dark on light is tried first, then light on dark. The desktop always draws black on
     * white, but what reaches the lens is a screen, and an inverted display — an accessibility
     * setting, not a theme this project controls — shows the code reversed. ZXing looks for
     * the corner marks as dark-light-dark in that order only, so the reversed code takes a
     * second pass over the negative. That pass runs whenever the first finds nothing, which
     * is nearly every frame; the scanner drops the frames it has no time for, so the cost is
     * a lower scan rate and never a queue.
     *
     * The picture is not turned upright first. A QR code reads the same at any rotation —
     * that is what its three corner marks are for — and ZXing finds them wherever they are.
     */
    fun decode(luminance: ByteArray, width: Int, height: Int, rowStride: Int = width): String? {
        if (width !in 1..MaxEdge || height !in 1..MaxEdge || rowStride < width) return null
        // In Long: a stride near Int.MAX_VALUE times a height in the thousands wraps round to
        // a small Int, and would pass this check on its way to reading outside the array.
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
        // Not found, bad checksum, bad format: the ordinary outcome, not a failure.
        null
    } catch (_: RuntimeException) {
        // The detector tripping over the picture. Also "nothing here"; see the class comment.
        null
    } finally {
        // What the Reader contract asks for between two uses of one reader. This reader's is
        // empty today; calling it means that stays ZXing's business and not an assumption here.
        reset()
    }

    /**
     * The rows without their padding.
     *
     * ZXing could be given the stride as the picture's width and told to crop, and would then
     * make this same copy itself, once for each pass. Made here it is made once, and the
     * length check in [decode] is the one that governs what gets read.
     */
    private fun packed(padded: ByteArray, width: Int, height: Int, rowStride: Int): ByteArray {
        val pixels = ByteArray(width * height)
        for (y in 0 until height) {
            padded.copyInto(pixels, y * width, y * rowStride, y * rowStride + width)
        }
        return pixels
    }
}
