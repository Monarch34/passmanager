package com.passmanager.desktop.link

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.awt.image.BufferedImage

/**
 * Always black on white, whatever the theme: a tinted code scans badly. The four-module white border belongs to the
 * code; in a dark window a scanner needs it to find the corners.
 */
@Composable
fun QrCode(text: String, size: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val pixels = with(density) { size.roundToPx() }.coerceIn(64, 2048)
    // Keyed on pixels: on a denser screen the code is drawn anew, not scaled and blurred.
    val bitmap = remember(text, pixels) { renderQr(text, pixels) }
    Image(
        bitmap = bitmap,
        contentDescription = "QR code to scan with the phone",
        contentScale = ContentScale.FillBounds,
        // Keeps the modules' edges sharp when stretched.
        filterQuality = FilterQuality.None,
        modifier = modifier
            .size(size)
            .background(Color.White, RoundedCornerShape(12.dp))
            .padding(4.dp),
    )
}

/** A whole number of pixels to a module. Not ZXing's writer, which pads the bitmap with extra white. */
internal fun renderQr(text: String, pixels: Int): ImageBitmap {
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
    )
    val modules = Encoder.encode(text, ErrorCorrectionLevel.M, hints).matrix
    val across = modules.width + 2 * QuietZoneModules
    val scale = (pixels / across).coerceAtLeast(1)
    val side = across * scale

    val image = BufferedImage(side, side, BufferedImage.TYPE_INT_RGB)
    val graphics = image.createGraphics()
    graphics.color = java.awt.Color.WHITE
    graphics.fillRect(0, 0, side, side)
    graphics.color = java.awt.Color.BLACK
    for (y in 0 until modules.height) {
        for (x in 0 until modules.width) {
            if (modules.get(x, y).toInt() == 1) {
                graphics.fillRect((x + QuietZoneModules) * scale, (y + QuietZoneModules) * scale, scale, scale)
            }
        }
    }
    graphics.dispose()
    return image.toComposeImageBitmap()
}

/** ISO/IEC 18004 asks for four modules of quiet zone on every side of a QR code. */
private const val QuietZoneModules = 4
