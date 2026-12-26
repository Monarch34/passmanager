package com.passmanager.crypto.random

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SecureRandomTest {

    @Test
    fun returns_exactly_the_requested_length() {
        for (size in listOf(1, 12, 16, 32, 64, 1024)) {
            assertEquals(size, secureRandomBytes(size).size, "size $size")
        }
    }

    @Test
    fun does_not_return_an_untouched_buffer() {
        assertFalse(secureRandomBytes(32).all { it == 0.toByte() })
    }

    @Test
    fun successive_requests_differ() {
        val first = secureRandomBytes(32)
        val second = secureRandomBytes(32)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun rejects_a_non_positive_size() {
        assertFailsWith<IllegalArgumentException> { secureRandomBytes(0) }
        assertFailsWith<IllegalArgumentException> { secureRandomBytes(-1) }
    }

    @Test
    fun rejects_an_absurd_size() {
        assertFailsWith<IllegalArgumentException> { secureRandomBytes(Int.MAX_VALUE) }
    }

    @Test
    fun distinct_sizes_are_all_serviceable() {
        assertTrue((1..64).all { secureRandomBytes(it).size == it })
    }
}
