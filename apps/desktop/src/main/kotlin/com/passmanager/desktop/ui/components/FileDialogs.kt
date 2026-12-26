package com.passmanager.desktop.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/** Null in previews and tests, where no dialog is opened. */
val LocalWindowFrame = staticCompositionLocalOf<Frame?> { null }

/** The platform's own dialogs, without a dependency. Both calls block until the dialog closes; call them on the event thread. */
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
