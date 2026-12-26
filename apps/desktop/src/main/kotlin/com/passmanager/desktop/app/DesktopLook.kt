package com.passmanager.desktop.app

import java.awt.Toolkit
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Whether a Linux desktop prefers dark, from the settings portal that GNOME and KDE both answer.
 * Blocks for the 20 ms that takes, a second at most. Null is no answer.
 *
 * The toolkit's own answer needs `libdbus-1.so`, a file only the development package installs, so
 * on an ordinary Linux it says "unknown", and "System" always meant light.
 */
fun desktopPrefersDark(): Boolean? = try {
    val process = ProcessBuilder(
        "gdbus", "call", "--session", "--timeout", "1",
        "--dest", "org.freedesktop.portal.Desktop",
        "--object-path", "/org/freedesktop/portal/desktop",
        "--method", "org.freedesktop.portal.Settings.ReadAll", "['org.freedesktop.appearance']",
    ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    val reply = process.inputStream.bufferedReader().readText()
    reply.takeIf { process.waitFor(1, TimeUnit.SECONDS) && process.exitValue() == 0 }?.let(::prefersDark)
} catch (_: IOException) {
    // No gdbus: Windows, macOS, or a desktop this cannot be put to.
    null
}

/** What a [reply] means as `gdbus` prints it: 1 is dark, 2 light, and 0, no preference, is light too. */
internal fun prefersDark(reply: String): Boolean? =
    Regex("'color-scheme': <uint32 (\\d)>").find(reply)?.let { it.groupValues[1] == "1" }

/**
 * How many pixels the desktop wants for each one an X window means: 2 in GNOME on a screen at 125% or
 * 150%, where Java says 1 and the window comes out at half its size. It is the number GTK goes by,
 * from XSETTINGS, which is not one desktop's own. Null where nobody says.
 */
fun desktopScale(): Int? = Toolkit.getDefaultToolkit().getDesktopProperty("gnome.Gdk/WindowScalingFactor") as? Int
