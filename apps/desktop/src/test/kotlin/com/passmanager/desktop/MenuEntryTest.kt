package com.passmanager.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class MenuEntryTest {

    @Test
    fun `R-DESKTOP-09 the menu entry names the class the running window has`() {
        // What AWT does with the class whose main() started it (XToolkit.getAWTAppClassName).
        val windowClass = Class.forName("com.passmanager.desktop.MainKt").name.replace('.', '-')
        assertEquals(windowClass, System.getProperty("passmanager.menuEntryGroup").substringAfter("StartupWMClass="))
    }
}
