package com.passmanager.desktop.data

import java.io.File

/** The platform's per-user data directory. `-Dpassmanager.data=<dir>` overrides it. */
object AppDirectories {

    fun dataDirectory(): File {
        System.getProperty("passmanager.data")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        return dataDirectory(System.getProperty("os.name"), System.getProperty("user.home"))
    }

    internal fun dataDirectory(os: String, home: String): File = when {
        // Not in AppData: Windows deletes what a Store application keeps there when it is uninstalled.
        os.startsWith("Windows") -> File(home, "PassManager")
        os.startsWith("Mac") -> File(home, "Library/Application Support/PassManager")
        else -> {
            val xdg = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                ?: File(home, ".local/share").path
            File(xdg, "passmanager")
        }
    }
}
