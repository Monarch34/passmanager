package com.passmanager.desktop.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/**
 * The window a file dialog should belong to. Provided by `main`; null in previews and tests,
 * where no dialog is ever opened.
 */
val LocalWindowFrame = staticCompositionLocalOf<Frame?> { null }

/**
 * The platform's own file dialogs, through AWT.
 *
 * `java.awt.FileDialog` is native on Windows and macOS and a plain X11 dialog on Linux. It is
 * also the only file picker on the JVM that needs no dependency, and a password manager's
 * dependency list is a security surface. Both calls block the event thread in a nested loop
 * until the dialog closes, which is how AWT modal dialogs work and is fine from a click
 * handler.
 */
object FileDialogs {

    fun open(parent: Frame?, title: String): File? {
        val dialog = FileDialog(parent, title, FileDialog.LOAD)
        dialog.isVisible = true
        val name = dialog.file ?: return null
        return File(dialog.directory ?: ".", name)
    }

    fun save(parent: Frame?, title: String, suggestedName: String): File? {
        val dialog = FileDialog(parent, title, FileDialog.SAVE)
        dialog.file = suggestedName
        dialog.isVisible = true
        val name = dialog.file ?: return null
        return File(dialog.directory ?: ".", name)
    }
}
