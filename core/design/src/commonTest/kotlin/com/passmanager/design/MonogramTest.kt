package com.passmanager.design

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MonogramTest {

    @Test
    fun `R-ICON-01 monogram returns the capital when title starts lower case`() {
        assertEquals("G", monogram("gmail", language = "en"))
    }

    @Test
    fun `R-ICON-01 monogram returns dotted capital I when title starts with i on a Turkish device`() {
        assertEquals("İ", monogram("istanbul kart", language = "tr"))
    }

    @Test
    fun `R-ICON-01 monogram returns dotted capital I when title starts with i on an Azerbaijani device`() {
        assertEquals("İ", monogram("iş bankı", language = "az"))
    }

    @Test
    fun `R-ICON-01 monogram returns plain capital I when title starts with i on an English device`() {
        assertEquals("I", monogram("instagram", language = "en"))
    }

    @Test
    fun `R-ICON-01 monogram returns plain capital I when title starts with dotless i`() {
        assertEquals("I", monogram("ısparta", language = "tr"))
    }

    @Test
    fun `R-ICON-01 monogram returns the Turkish capital when title starts with a Turkish letter`() {
        assertEquals("Ş", monogram("şekerbank", language = "tr"))
    }

    @Test
    fun `R-ICON-01 monogram returns the first letter when title starts with spaces`() {
        assertEquals("N", monogram("  netflix", language = "en"))
    }

    @Test
    fun `R-ICON-01 monogram returns the digit when title starts with a digit`() {
        assertEquals("1", monogram("1password", language = "en"))
    }

    @Test
    fun `R-ICON-01 monogram keeps the accent when the letter is typed as letter and combining mark`() {
        assertEquals("É", monogram("éposta", language = "en"))
    }

    @Test
    fun `R-ICON-02 monogram returns null when title starts with an emoji`() {
        assertNull(monogram("🏦 Ziraat", language = "tr"))
    }

    @Test
    fun `R-ICON-02 monogram returns null when title starts with a symbol`() {
        assertNull(monogram("#work", language = "en"))
    }

    @Test
    fun `R-ICON-02 monogram returns null when title is blank`() {
        assertNull(monogram("   ", language = "en"))
    }
}
