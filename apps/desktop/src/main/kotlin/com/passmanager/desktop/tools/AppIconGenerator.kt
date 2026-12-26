package com.passmanager.desktop.tools

import com.passmanager.desktop.ui.components.appIcons
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/** Renders the packaging icons from the code that draws the mark in the app. Run by the `generateAppIcons` task. */
fun main(args: Array<String>) {
    val outDir = File(args.firstOrNull() ?: error("usage: AppIconGenerator <outputDir>"))
    outDir.mkdirs()

    val icons = appIcons()
    ImageIO.write(withDockMargin(icons.last()), "png", File(outDir, "app-icon.png"))
    writeIco(File(outDir, "app-icon.ico"), icons)
    writeStoreIcons(File(outDir, "store"))
}

/** Named as AppxManifest.xml and Windows look for them. The "unplated" ones keep the taskbar from drawing a square behind. */
private fun writeStoreIcons(outDir: File) {
    outDir.mkdirs()
    fun write(px: Int, name: String) = ImageIO.write(appIcons(listOf(px)).single(), "png", File(outDir, "$name.png"))

    write(50, "StoreLogo")
    write(150, "Square150x150Logo")
    write(44, "Square44x44Logo")
    for (px in listOf(16, 24, 32, 48, 256)) {
        write(px, "Square44x44Logo.targetsize-${px}_altform-unplated")
        write(px, "Square44x44Logo.targetsize-${px}_altform-lightunplated")
    }
}

/** Linux docks expect a margin, 104 of 128. A Windows taskbar adds its own, so the .ico has none. */
private fun withDockMargin(icon: BufferedImage): BufferedImage {
    val edge = icon.width * 128 / 104
    val canvas = BufferedImage(edge, edge, BufferedImage.TYPE_INT_ARGB)
    val g = canvas.createGraphics()
    g.drawImage(icon, (edge - icon.width) / 2, (edge - icon.height) / 2, null)
    g.dispose()
    return canvas
}

/** An .ico with PNG entries, which Windows reads since Vista. */
private fun writeIco(target: File, icons: List<BufferedImage>) {
    val payloads = icons.map { icon ->
        ByteArrayOutputStream().also { ImageIO.write(icon, "png", it) }.toByteArray()
    }

    val out = ByteArrayOutputStream()
    // Little-endian throughout.
    out.u16(0)              // reserved
    out.u16(1)              // resource type: 1 = icon
    out.u16(icons.size)

    var offset = 6 + 16 * icons.size
    icons.forEachIndexed { index, icon ->
        // 256 is written as 0.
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
