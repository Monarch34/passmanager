package com.passmanager.desktop.app

import kotlin.test.Test
import kotlin.test.assertEquals

/** What the desktop's answer means, on replies as `gdbus` prints them. */
class DesktopLookTest {

    private fun reply(scheme: Int) =
        "({'org.freedesktop.appearance': {'contrast': <uint32 0>, 'color-scheme': <uint32 $scheme>}},)"

    @Test
    fun `R-DESKTOP-11 the theme is dark when the desktop prefers dark`() {
        assertEquals(true, prefersDark(reply(1)))
    }

    @Test
    fun `R-DESKTOP-11 the theme is light when the desktop prefers light or nothing`() {
        assertEquals(listOf<Boolean?>(false, false), listOf(prefersDark(reply(2)), prefersDark(reply(0))))
    }

    @Test
    fun `R-DESKTOP-11 the theme is unknown when the desktop does not say`() {
        assertEquals(null, prefersDark("({'org.freedesktop.appearance': {}},)"))
    }
}
