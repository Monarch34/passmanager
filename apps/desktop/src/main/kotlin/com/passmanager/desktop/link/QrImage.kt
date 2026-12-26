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
 * The QR the phone scans, drawn in plain black on plain white.
 *
 * Always those two colours, whatever the theme: a scanner wants contrast, not a palette, and
 * a QR tinted to match a dark window is the one that fails at arm's length. Error correction
 * level M is the level the 1.x line used and what a ~190-byte payload needs to stay readable
 * from a laptop screen with some glare.
 *
 * The white border is the standard's four modules and is drawn by the encoder, as part of the
 * code, rather than approximated with padding around it. A scanner finds the three corner
 * marks by the light-dark rhythm that starts *outside* them; in a dark window a border of two
 * modules leaves that rhythm starting on the window's own near-black, and the phone then
 * needs several frames for what should take one.
 */
@Composable
fun QrCode(text: String, size: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val pixels = with(density) { size.roundToPx() }.coerceIn(64, 2048)
    // Keyed on the pixel size, not the dp size: a drag to a 200 % monitor re-renders the
    // modules instead of scaling a raster and blurring their edges.
    val bitmap = remember(text, pixels) { renderQr(text, pixels) }
    Image(
        bitmap = bitmap,
        contentDescription = "QR code to scan with the phone",
        contentScale = ContentScale.FillBounds,
        // Nearest neighbour: a module's edge stays an edge when the bitmap is stretched the
        // last few pixels to the pane's size, instead of becoming a grey ramp.
        filterQuality = FilterQuality.None,
        modifier = modifier
            .size(size)
            .background(Color.White, RoundedCornerShape(12.dp))
            .padding(4.dp),
    )
}

/**
 * Draws the code with a whole number of pixels to every module, as large as [pixels] allows.
 *
 * ZXing's own writer would do the same and then centre the result in a bitmap of exactly the
 * size asked for, which at most sizes leaves a band of spare white around it — a sixth of the
 * width, at the size the pairing pane uses. Here the bitmap is exactly the code and its quiet
 * zone, and the pane stretches it to fit without smoothing, so every module the screen can
 * afford goes to the phone's camera.
 */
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
