package com.passmanager.desktop.ui.components

import com.passmanager.design.LogoPalette
import kotlin.test.Test
import kotlin.test.assertEquals

class ShieldArtTest {

    @Test
    fun `R-DESKTOP-16 the mark comes at every size a desktop asks for`() {
        assertEquals(listOf(16, 24, 32, 48, 64, 128, 256), appIcons().map { it.width })
    }

    /** The circuit lines, the ring and both halves have a colour each; a part left out takes its own away. */
    @Test
    fun `R-DESKTOP-16 the mark holds every part of the phone's drawing`() {
        val icon = appIcons().last()
        val shown = icon.getRGB(0, 0, icon.width, icon.height, null, 0, icon.width).toSet()
        val inks = with(LogoPalette) { listOf(TEAL_DARK, TEAL_LIGHT, INNER_LEFT, INNER_RIGHT, CIRCUIT_LEFT, CIRCUIT_RIGHT) }
        assertEquals(emptyList(), inks.filter { it.toInt() !in shown })
    }
}
