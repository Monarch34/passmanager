package com.passmanager.desktop.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Toolkit
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.SystemFlavorMap
import java.awt.datatransfer.Transferable

/** Clears a secret after [clearAfterSeconds], and only if the clipboard still holds it. A clipboard manager that ignores [SecretText]'s mark may keep it anyway. */
class SecureClipboard(
    private val scope: CoroutineScope,
    private val system: () -> Clipboard = { Toolkit.getDefaultToolkit().systemClipboard },
    private val now: () -> Long = ::steadyMillis,
    private val clearAfterSeconds: () -> Int,
) {
    private var clearJob: Job? = null
    private var ours: String? = null

    /** 0 = until something else is copied. */
    val keepsSeconds: Int get() = clearAfterSeconds()

    fun copy(text: String, sensitive: Boolean) {
        clearJob?.cancel()
        clearJob = null
        ours = null
        runCatching { system().setContents(if (sensitive) SecretText(text) else StringSelection(text), null) }
        if (!sensitive) return

        val seconds = clearAfterSeconds()
        if (seconds <= 0) return
        ours = text
        val until = now() + seconds * 1_000L
        clearJob = scope.launch {
            // In short steps: a delay does not count the time the computer sleeps.
            while (now() < until) delay(minOf(until - now(), 1_000L))
            clearIfStillOurs()
        }
    }

    /** Call on lock and on exit. */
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

/** Text with a mark beside it that asks clipboard histories not to keep it. */
private class SecretText(text: String) : Transferable {
    private val plain = StringSelection(text)

    override fun getTransferDataFlavors(): Array<DataFlavor> = plain.transferDataFlavors + Mark

    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == Mark || plain.isDataFlavorSupported(flavor)

    override fun getTransferData(flavor: DataFlavor): Any =
        if (flavor == Mark) "secret".encodeToByteArray() else plain.getTransferData(flavor)

    private companion object {
        val Mark = DataFlavor("application/x-passmanager-secret;class=\"[B\"").also { mark ->
            val names = SystemFlavorMap.getDefaultFlavorMap() as SystemFlavorMap
            // Windows: neither in the history nor on the owner's other devices, whatever the content.
            names.addUnencodedNativeForFlavor(mark, "ExcludeClipboardContentFromMonitorProcessing")
            // KDE's, which other clipboard managers on Linux follow. Its content has to be "secret".
            names.addUnencodedNativeForFlavor(mark, "x-kde-passwordManagerHint")
        }
    }
}
