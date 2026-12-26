package com.passmanager.desktop.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.SystemFlavorMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SecretMarkTest {

    private val system = Clipboard("test")

    private fun copy(text: String, sensitive: Boolean) =
        SecureClipboard(CoroutineScope(Dispatchers.Unconfined), { system }) { 0 }.copy(text, sensitive)

    /** By the names other programs see. */
    private fun onClipboard(): Map<String, DataFlavor> {
        val names = SystemFlavorMap.getDefaultFlavorMap() as SystemFlavorMap
        return system.availableDataFlavors.flatMap { flavor -> names.getNativesForFlavor(flavor).map { it to flavor } }.toMap()
    }

    @Test
    fun `R-CLIPBOARD-06 a copied secret asks clipboard histories not to keep it`() {
        copy("hunter2", sensitive = true)

        for (name in Marks) {
            assertEquals("secret", (system.getData(onClipboard().getValue(name)) as ByteArray).decodeToString())
        }
        assertEquals("hunter2", system.getData(DataFlavor.stringFlavor))
    }

    @Test
    fun `R-CLIPBOARD-06 what is not secret is copied without the mark`() {
        copy("omar", sensitive = false)

        assertFalse(onClipboard().keys.any { it in Marks })
        assertEquals("omar", system.getData(DataFlavor.stringFlavor))
    }

    private companion object {
        val Marks = listOf("ExcludeClipboardContentFromMonitorProcessing", "x-kde-passwordManagerHint")
    }
}
