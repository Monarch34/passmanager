package com.passmanager.desktop.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Toolkit
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

/**
 * Copies a value to the system clipboard and takes it back after a while.
 *
 * The clipboard is shared with every other application on the machine and, on most desktops,
 * with a clipboard-history manager. Nothing here can stop a manager that already recorded the
 * value; what this does is bound the window. A secret is cleared after [clearAfterSeconds]
 * seconds — and only if the clipboard still holds it, because overwriting something the user
 * copied in the meantime would be a second surprise on top of the first.
 */
class SecureClipboard(
    private val scope: CoroutineScope,
    private val system: () -> Clipboard = { Toolkit.getDefaultToolkit().systemClipboard },
    private val clearAfterSeconds: () -> Int,
) {
    private var clearJob: Job? = null
    private var ours: String? = null

    /** How long a secret copied now would stay; 0 = until something else is copied. */
    val keepsSeconds: Int get() = clearAfterSeconds()

    fun copy(text: String, sensitive: Boolean) {
        clearJob?.cancel()
        clearJob = null
        ours = null
        runCatching { system().setContents(StringSelection(text), null) }
        if (!sensitive) return

        val seconds = clearAfterSeconds()
        if (seconds <= 0) return
        ours = text
        clearJob = scope.launch {
            delay(seconds * 1_000L)
            clearIfStillOurs()
        }
    }

    /** Called on lock and on exit: whatever this application put there should not outlive it. */
    fun clearIfStillOurs() {
        clearJob?.cancel()
        clearJob = null
        val expected = ours ?: return
        ours = null
        runCatching {
            val clipboard = system()
            val current = clipboard.getData(DataFlavor.stringFlavor) as? String
            if (current == expected) clipboard.setContents(StringSelection(""), null)
        }
    }
}
