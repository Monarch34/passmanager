package com.passmanager.items

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class InitialOfTest {

    private val turkish = Locale.forLanguageTag("tr-TR")

    @Test
    fun `a dotted i stays dotted under a turkish locale`() {
        assertEquals("İ", initialOf("istanbul kart", turkish))
        assertEquals("I", initialOf("ısparta", turkish))
    }

    @Test
    fun `turkish letters capitalise to themselves`() {
        assertEquals("Ş", initialOf("şekerbank", turkish))
        assertEquals("Ç", initialOf("çağrı", turkish))
    }

    @Test
    fun `a name starting outside the basic plane is not cut in half`() {
        assertEquals("🏦", initialOf("🏦 bank", Locale.ROOT))
    }

    @Test
    fun `blank gives nothing`() {
        assertEquals("", initialOf("   ", Locale.ROOT))
    }
}
