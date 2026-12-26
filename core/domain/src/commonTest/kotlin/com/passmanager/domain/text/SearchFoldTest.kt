package com.passmanager.domain.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SearchFoldTest {

    @Test
    fun `every i collapses onto one letter`() {
        assertEquals("iiii", "Iİıi".foldForSearch())
    }

    @Test
    fun `R-SEARCH-01 a title with a dotted capital is found by a plain query`() {
        assertTrue("İstanbul Kart".foldForSearch().contains("istanbul".foldForSearch()))
        assertTrue("ISPARTA".foldForSearch().contains("ısparta".foldForSearch()))
    }

    @Test
    fun `R-SEARCH-01 turkish letters match their keyboard-less spelling in both directions`() {
        assertEquals("sisli", "Şişli".foldForSearch())
        assertEquals("gulcin ozdag", "Gülçin Özdağ".foldForSearch())
        assertEquals("Şişli".foldForSearch(), "sisli".foldForSearch())
    }

    @Test
    fun `circumflex vowels fold onto their base`() {
        assertEquals("kagit hala yuksek", "Kâğıt hâlâ yüksek".foldForSearch())
    }

    @Test
    fun `the result is never longer than the input`() {
        val s = "İİİ ŞĞÇÖÜ ıi"
        assertEquals(s.length, s.foldForSearch().length)
    }

    @Test
    fun `other scripts pass through lower cased`() {
        assertEquals("straße αβγ", "STRAßE ΑΒΓ".foldForSearch())
    }
}
