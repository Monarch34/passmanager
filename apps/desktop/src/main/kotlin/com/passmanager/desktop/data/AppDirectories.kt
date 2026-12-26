package com.passmanager.desktop.data

import java.io.File

/**
 * Where the desktop keeps its vault: the platform's per-user application data directory.
 *
 * Linux follows the XDG base directory specification (`$XDG_DATA_HOME`, else
 * `~/.local/share`), Windows uses `%APPDATA%`, macOS `~/Library/Application Support`. None of
 * these is a cloud-synced or a shared location by default, which matches the phone: the vault
 * leaves the machine only as an export the user asked for.
 *
 * `-Dpassmanager.data=<dir>` overrides all of it — for a portable install, or for running two
 * vaults side by side while testing — and is the only knob.
 */
object AppDirectories {

    fun dataDirectory(): File {
        System.getProperty("passmanager.data")?.takeIf { it.isNotBlank() }?.let { return File(it) }

        val home = System.getProperty("user.home")
        val os = System.getProperty("os.name").lowercase()
        return when {
            os.contains("win") -> {
                val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                    ?: File(home, "AppData/Roaming").path
                File(appData, "PassManager")
            }
            os.contains("mac") -> File(home, "Library/Application Support/PassManager")
            else -> {
                val xdg = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                    ?: File(home, ".local/share").path
                File(xdg, "passmanager")
            }
        }
    }
}
