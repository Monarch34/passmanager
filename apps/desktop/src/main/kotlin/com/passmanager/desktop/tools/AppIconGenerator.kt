package com.passmanager.desktop.tools

import com.passmanager.desktop.ui.components.appIcons
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * Renders the packaging icons (`app-icon.png`, `app-icon.ico`) from the same code the
 * running app draws its mark with, so they cannot drift from it.
 *
 * Checked-in icon binaries are the only copies of a mark that cannot follow a palette or
 * coordinate edit, which is exactly how an installer icon ends up showing older art than the
 * running app. Regenerating them at build time (the `generateAppIcons` task) closes that
 * channel.
 */
fun main(args: Array<String>) {
    val outDir = File(args.firstOrNull() ?: error("usage: AppIconGenerator <outputDir>"))
    outDir.mkdirs()

    val icons = appIcons()
    ImageIO.write(withDockMargin(icons.last()), "png", File(outDir, "app-icon.png"))
    writeIco(File(outDir, "app-icon.ico"), icons)
}

/**
 * The mark with the margin a Linux dock expects round it: 104 of 128, as the desktop's own square
 * icons are drawn. Filling the canvas made ours the largest tile in the row. A Windows taskbar
 * adds that margin itself, so the .ico carries none.
 */
private fun withDockMargin(icon: BufferedImage): BufferedImage {
    val edge = icon.width * 128 / 104
    val canvas = BufferedImage(edge, edge, BufferedImage.TYPE_INT_ARGB)
    val g = canvas.createGraphics()
    g.drawImage(icon, (edge - icon.width) / 2, (edge - icon.height) / 2, null)
    g.dispose()
    return canvas
}

/**
 * Writes a multi-size .ico whose entries are PNG payloads. Windows Vista and later read
 * PNG-compressed entries directly, so there is no need for the older BMP/DIB form (which
 * would also need a hand-built AND mask for the transparent corners of the rounded plate).
 */
private fun writeIco(target: File, icons: List<BufferedImage>) {
    val payloads = icons.map { icon ->
        ByteArrayOutputStream().also { ImageIO.write(icon, "png", it) }.toByteArray()
    }

    val out = ByteArrayOutputStream()
    // ICONDIR — everything in the container is little-endian.
    out.u16(0)              // reserved
    out.u16(1)              // resource type: 1 = icon
    out.u16(icons.size)

    var offset = 6 + 16 * icons.size
    icons.forEachIndexed { index, icon ->
        // 256 does not fit in a byte; the format spells it 0.
        val dimension = if (icon.width >= 256) 0 else icon.width
        out.write(dimension)    // width
        out.write(dimension)    // height
        out.write(0)            // palette entry count: 0 = truecolour
        out.write(0)            // reserved
        out.u16(1)              // colour planes
        out.u16(32)             // bits per pixel
        out.u32(payloads[index].size)
        out.u32(offset)
        offset += payloads[index].size
    }

    payloads.forEach { out.write(it) }
    target.writeBytes(out.toByteArray())
}

private fun ByteArrayOutputStream.u16(value: Int) {
    write(value and 0xFF)
    write((value ushr 8) and 0xFF)
}

private fun ByteArrayOutputStream.u32(value: Int) {
    write(value and 0xFF)
    write((value ushr 8) and 0xFF)
    write((value ushr 16) and 0xFF)
    write((value ushr 24) and 0xFF)
}
