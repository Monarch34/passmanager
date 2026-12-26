package com.passmanager.domain.item

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SecretTextTest {

    @Test
    fun `the bytes handed out are the text in UTF-8`() {
        val field = SecretText.of("pässwörd")
        field.toSecret().use { secret ->
            assertContentEquals("pässwörd".encodeToByteArray(), secret.toByteArray())
        }
    }

    @Test
    fun `destroying the copy leaves the field intact`() {
        val field = SecretText.of("hunter2")
        field.toSecret().destroy()
        assertEquals("hunter2", field.reveal { it })
    }

    @Test
    fun `an empty field gives an empty secret`() {
        SecretText.Empty.toSecret().use { assertTrue(it.size == 0) }
    }
}
