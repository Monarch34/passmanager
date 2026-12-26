package com.passmanager.desktop.app

import java.awt.Toolkit
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * From the settings portal of GNOME and KDE; null when there is no answer. Blocks for a second at most.
 *
 * The toolkit's own answer needs `libdbus-1.so`, which only the development package installs.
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
    // No gdbus: not Linux, or a desktop without it.
    null
}

/** [reply] is what `gdbus` prints: 1 is dark, 2 is light, 0 is no preference and counts as light. */
internal fun prefersDark(reply: String): Boolean? =
    Regex("'color-scheme': <uint32 (\\d)>").find(reply)?.let { it.groupValues[1] == "1" }

/** GTK's window scale: 2 in GNOME at 125% or 150%, where Java says 1 and would draw at half size. Null when unknown. */
fun desktopScale(): Int? = Toolkit.getDefaultToolkit().getDesktopProperty("gnome.Gdk/WindowScalingFactor") as? Int
