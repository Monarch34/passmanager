package com.passmanager.design

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadableSizeTest {

    private fun assertReads(written: String, bytes: Long) =
        assertEquals(written, readableSize(bytes).replace('\u00A0', ' '), "$bytes")

    @Test
    fun `R-ATTACH-10 a size is written in the largest unit it fills`() {
        assertReads("0 bytes", 0)
        assertReads("1 byte", 1)
        assertReads("1023 bytes", 1023)
        assertReads("1 KB", 1024)
        assertReads("1023 KB", 1024 * 1024 - 1)
        assertReads("1 MB", 1024 * 1024)
        assertReads("2000 MB", 2000L * 1024 * 1024)
    }

    @Test
    fun `R-ATTACH-10 a tenth is written below ten and only when there is one`() {
        assertReads("4.5 KB", 4 * 1024 + 512)
        assertReads("9.9 MB", 10L * 1024 * 1024 - 1)
        assertReads("10 MB", 10L * 1024 * 1024 + 900 * 1024)
    }

    @Test
    fun `R-ATTACH-10 the unit stays on the line of its number`() {
        for (bytes in listOf(12L, 12L * 1024, 12L * 1024 * 1024)) {
            assertEquals('\u00A0', readableSize(bytes)[2], "$bytes")
        }
    }
}
