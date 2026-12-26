package com.passmanager.pairing

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The decoder against pictures drawn by ZXing's own writer, with the error correction and the
 * character set the desktop draws its pairing QR with — so the modules in a fixture here are
 * the modules the phone will be shown.
 *
 * A picture is a luminance plane shaped like a camera frame: wider than it is tall, the code
 * off to one side, 0 for black and 255 for white. Nothing here needs a device, which is the
 * point of [QrDecoder] taking bytes.
 */
class QrDecoderTest {

    /** The shape and the size of a real pairing QR: three addresses, a key, a name, an expiry. */
    private val pairingText =
        """{"v":2,"ips":["192.168.1.20","10.8.0.2","fd12:3456:789a:1:1c2d:3eff:fe4f:5a6b"],""" +
            """"port":48792,"spk":"BwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwc",""" +
            """"name":"home-workstation","exp":1800000240}"""

    private class Picture(val bytes: ByteArray, val width: Int, val height: Int, val stride: Int = width) {

        fun decode(): String? = QrDecoder.decode(bytes, width, height, stride)

        /** The same rows, each followed by bytes that belong to nobody, as a camera pads them. */
        fun padded(stride: Int, random: Random): Picture {
            val out = random.nextBytes(stride * height)
            for (y in 0 until height) bytes.copyInto(out, y * stride, y * width, (y + 1) * width)
            return Picture(out, width, height, stride)
        }

        /** A quarter turn clockwise, which swaps the width and the height. */
        fun turned(): Picture {
            val out = ByteArray(bytes.size)
            for (y in 0 until height) {
                for (x in 0 until width) out[x * height + (height - 1 - y)] = bytes[y * width + x]
            }
            return Picture(out, height, width)
        }

        fun negative(): Picture =
            Picture(ByteArray(bytes.size) { (bytes[it].toInt() xor 0xFF).toByte() }, width, height)

        /** More white to the right, until the picture is [to] pixels wide. */
        fun widened(to: Int): Picture {
            val out = ByteArray(to * height) { 0xFF.toByte() }
            for (y in 0 until height) bytes.copyInto(out, y * to, y * width, (y + 1) * width)
            return Picture(out, to, height)
        }

        /**
         * Roughly what a camera makes of it: edges a pixel soft, black that is dark grey and
         * white that is light grey, and noise on every pixel.
         */
        fun photographed(random: Random): Picture {
            val out = ByteArray(bytes.size)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    var sum = 0
                    var count = 0
                    for (v in maxOf(y - 1, 0)..minOf(y + 1, height - 1)) {
                        for (u in maxOf(x - 1, 0)..minOf(x + 1, width - 1)) {
                            sum += bytes[v * width + u].toInt() and 0xFF
                            count++
                        }
                    }
                    out[y * width + x] = (60 + sum / count * 130 / 255 + random.nextInt(-12, 13)).toByte()
                }
            }
            return Picture(out, width, height)
        }

        /** This picture with [margin] pixels of one [shade] on every side of it. */
        fun surrounded(shade: Int, margin: Int): Picture {
            val wide = width + 2 * margin
            val out = ByteArray(wide * (height + 2 * margin)) { shade.toByte() }
            for (y in 0 until height) {
                bytes.copyInto(out, (y + margin) * wide + margin, y * width, (y + 1) * width)
            }
            return Picture(out, wide, height + 2 * margin)
        }
    }

    /**
     * [text] as a QR of [scale] pixels per module inside a quiet zone of [quiet] modules, on a
     * white frame with [spare] more columns to its right.
     */
    private fun draw(text: String, scale: Int = 5, quiet: Int = 4, spare: Int = 120): Picture {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to quiet,
        )
        // Asked for at zero size, the writer answers with one pixel per module.
        val modules = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val width = modules.width * scale + spare
        val height = modules.height * scale
        val bytes = ByteArray(width * height) { 0xFF.toByte() }
        for (y in 0 until height) {
            for (x in 0 until modules.width * scale) {
                if (modules[x / scale, y / scale]) bytes[y * width + x] = 0
            }
        }
        return Picture(bytes, width, height)
    }

    @Test
    fun `a pairing QR drawn black on white decodes to exactly its text`() {
        val size = pairingText.encodeToByteArray().size
        assertTrue(size in 180..200, "the fixture is $size bytes and a pairing QR is about 190")
        for (scale in 4..6) {
            assertEquals(pairingText, draw(pairingText, scale).decode(), "at $scale px per module")
        }
    }

    @Test
    fun `rows padded with garbage decode identically`() {
        val picture = draw(pairingText)
        val padded = picture.padded(picture.width + 13, Random(20260917))
        assertEquals(pairingText, padded.decode())
    }

    @Test
    fun `a padded plane may end where its last row does`() {
        val picture = draw(pairingText)
        val padded = picture.padded(picture.width + 13, Random(1))
        val needed = padded.stride * (padded.height - 1) + padded.width
        val exact = Picture(padded.bytes.copyOf(needed), padded.width, padded.height, padded.stride)
        assertEquals(pairingText, exact.decode())
        val short = Picture(padded.bytes.copyOf(needed - 1), padded.width, padded.height, padded.stride)
        assertNull(short.decode())
    }

    @Test
    fun `a picture turned by a quarter decodes`() {
        val turned = draw(pairingText).turned()
        assertTrue(turned.height > turned.width, "the turn did not swap the sides")
        assertEquals(pairingText, turned.decode())
    }

    @Test
    fun `white on black decodes`() {
        assertEquals(pairingText, draw(pairingText).negative().decode())
    }

    @Test
    fun `a soft grey noisy picture decodes`() {
        // At five pixels a module, where it holds whatever the seed: none of a hundred failed
        // when this was written. At four about one in ten did and at three one in four, and
        // that is not this test's business. It is what the scanner's many frames a second are
        // for, and why it asks the camera for more than the default 640×480.
        for (seed in 1..5) {
            val photographed = draw(pairingText).photographed(Random(seed))
            assertEquals(pairingText, photographed.decode(), "with seed $seed")
        }
    }

    @Test
    fun `a two module border inside a dark window is enough`() {
        // How the desktop shows it: no margin from the writer, and a white card that ends some
        // eight density-independent pixels from a code about 216 across. That is two or three
        // modules of quiet zone, not the four the standard asks for — and in the dark theme
        // there is a dark window around it.
        val shown = draw(pairingText, quiet = 2, spare = 0).surrounded(shade = 0x1C, margin = 90)
        assertEquals(pairingText, shown.decode())
    }

    @Test
    fun `text outside Latin-1 comes back as it went in`() {
        val text = """{"v":2,"ips":["192.168.1.20"],"port":48792,"name":"Büro'nun bilgisayarı · 書斎"}"""
        assertEquals(text, draw(text).decode())
    }

    @Test
    fun `a blank plane and a plane of noise hold no code`() {
        for (shade in listOf(0x00, 0x80, 0xFF)) {
            assertNull(QrDecoder.decode(ByteArray(640 * 480) { shade.toByte() }, 640, 480))
        }
        assertNull(QrDecoder.decode(Random(48792).nextBytes(640 * 480), 640, 480))
        assertNull(QrDecoder.decode(Random(48792).nextBytes(653 * 480), 640, 480, rowStride = 653))
    }

    @Test
    fun `bad arguments return null and do not throw`() {
        val picture = draw(pairingText)
        val bytes = picture.bytes
        val width = picture.width
        val height = picture.height
        assertEquals(pairingText, QrDecoder.decode(bytes, width, height), "the picture itself is good")

        assertNull(QrDecoder.decode(bytes, 0, height))
        assertNull(QrDecoder.decode(bytes, width, 0))
        assertNull(QrDecoder.decode(bytes, -width, height))
        assertNull(QrDecoder.decode(bytes, width, -height))
        assertNull(QrDecoder.decode(bytes, Int.MIN_VALUE, Int.MIN_VALUE))
        assertNull(QrDecoder.decode(ByteArray(0), 0, 0))

        assertNull(QrDecoder.decode(bytes, width, height, rowStride = width - 1))
        assertNull(QrDecoder.decode(bytes, width, height, rowStride = 0))
        assertNull(QrDecoder.decode(bytes, width, height, rowStride = -1))

        assertNull(QrDecoder.decode(bytes.copyOf(bytes.size - 1), width, height))
        assertNull(QrDecoder.decode(bytes, width, height + 1))
        assertNull(QrDecoder.decode(bytes, width, height, rowStride = width + 1))
        assertNull(QrDecoder.decode(ByteArray(0), width, height))

        assertNull(QrDecoder.decode(bytes, Int.MAX_VALUE, Int.MAX_VALUE))
        assertNull(QrDecoder.decode(bytes, 1, 4096, rowStride = Int.MAX_VALUE))
        // 2^21 times 2048 rows is 2^32, which is 0 to an Int: a length check done in Int
        // would ask for one byte, pass, and then read two megabytes past the array.
        assertNull(QrDecoder.decode(bytes, 1, 2049, rowStride = 1 shl 21))
    }

    @Test
    fun `a side of 4096 is read and one pixel more is refused`() {
        // The refused pictures hold a code that would decode, so it is the cap refusing them.
        val picture = draw(pairingText)
        assertEquals(pairingText, picture.widened(4096).decode())
        assertNull(picture.widened(4097).decode())
        assertEquals(pairingText, picture.widened(4096).turned().decode())
        assertNull(picture.widened(4097).turned().decode())
    }
}
