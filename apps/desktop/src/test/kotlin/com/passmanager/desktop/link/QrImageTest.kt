package com.passmanager.desktop.link

import androidx.compose.ui.graphics.toAwtImage
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The picture the pairing pane shows, read back by the decoder the phone uses.
 *
 * The QR's text is the handshake's prologue, byte for byte, so "it scans" is not enough: what
 * comes out of the picture has to be exactly what went in, including a computer name with
 * letters outside ASCII.
 */
class QrImageTest {

    private val text =
        """{"v":2,"ips":["192.168.1.20","10.0.0.7"],"port":48792,"spk":"BwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwc","name":"büro-pc","exp":1800000240}"""

    private fun read(pixels: Int): String {
        val image = renderQr(text, pixels).toAwtImage()
        val argb = IntArray(image.width * image.height)
        image.getRGB(0, 0, image.width, image.height, argb, 0, image.width)
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(image.width, image.height, argb)))
        return QRCodeReader().decode(bitmap, mapOf(DecodeHintType.CHARACTER_SET to "UTF-8")).text
    }

    @Test
    fun `the drawn code reads back as exactly the text it was drawn from`() {
        for (pixels in listOf(256, 372, 512, 768)) assertEquals(text, read(pixels), "at $pixels px")
    }

    @Test
    fun `the picture is the code and its quiet zone with nothing to spare`() {
        val image = renderQr(text, 372).toAwtImage()
        assertEquals(image.width, image.height)
        assertTrue(image.width <= 372, "never larger than asked")
        // A whole number of pixels per module means the side divides evenly into modules.
        val white = 0xFFFFFF
        var border = 0
        while ((image.getRGB(border, image.height / 2) and 0xFFFFFF) == white) border++
        val scale = border / 4
        assertTrue(scale >= 1 && border == 4 * scale, "the quiet zone is four whole modules, found $border px")
        assertEquals(0, image.width % scale)
    }

    @Test
    fun `a size too small for the code draws one pixel to a module rather than nothing`() {
        val tiny = renderQr(text, 16).toAwtImage()
        val roomy = renderQr(text, 372).toAwtImage()
        // The same number of modules across, at a scale of one: no scanner reads that, and the
        // pane never asks for it, but a window dragged very small must not divide by zero.
        assertTrue(tiny.width > 16 && roomy.width % tiny.width == 0)
    }
}
