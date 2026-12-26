package com.passmanager.link.noise

import com.passmanager.link.hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SasTest {

    private val hash = hex("f8a87aa8add4fea6e33365b89637486c2f6564546ce29d1df9ce9abf78c507d7")

    @Test
    fun `six digits deterministic and bound to both inputs`() {
        val sas = Sas.from(hash, "123456")
        assertEquals(6, sas.length)
        assertTrue(sas.all { it in '0'..'9' })
        assertEquals(sas, Sas.from(hash, "123456"))
        assertNotEquals(sas, Sas.from(hash, "123457"))
        assertNotEquals(sas, Sas.from(ByteArray(32), "123456"))
    }

    @Test
    fun `inputs are checked`() {
        assertFailsWith<IllegalArgumentException> { Sas.from(ByteArray(31), "123456") }
        assertFailsWith<IllegalArgumentException> { Sas.from(hash, "12345") }
        assertFailsWith<IllegalArgumentException> { Sas.from(hash, "12345a") }
    }

    @Test
    fun `displayed in pairs`() {
        assertEquals("72 54 80", Sas.display("725480"))
        assertFailsWith<IllegalArgumentException> { Sas.display("12345") }
    }
}
