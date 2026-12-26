package com.passmanager.data

import com.passmanager.crypto.hash.sha256
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClipboardOwnershipTest {

    private val ours = digest("correct horse battery staple")

    @Test
    fun `R-CLIPBOARD-01 a readable clipboard still holding our secret is cleared`() {
        assertTrue(
            ClipboardOwnership.shouldClear(
                readable = true,
                currentDigest = digest("correct horse battery staple"),
                ours = ours,
            )
        )
    }

    @Test
    fun `R-CLIPBOARD-01 a readable clipboard holding something else is left alone`() {
        assertFalse(
            ClipboardOwnership.shouldClear(
                readable = true,
                currentDigest = digest("https://example.org/copied-since"),
                ours = ours,
            )
        )
    }

    @Test
    fun `text that differs from ours by one trailing space is not ours`() {
        assertFalse(
            ClipboardOwnership.shouldClear(
                readable = true,
                currentDigest = digest("correct horse battery staple "),
                ours = ours,
            )
        )
    }

    @Test
    fun `a readable clipboard with nothing that could be ours is left alone`() {
        assertFalse(ClipboardOwnership.shouldClear(readable = true, currentDigest = null, ours = ours))
    }

    @Test
    fun `a clipboard we are not allowed to read is cleared without knowing`() {
        assertTrue(ClipboardOwnership.shouldClear(readable = false, currentDigest = null, ours = ours))
    }

    @Test
    fun `not being allowed to read outranks any digest passed alongside`() {
        assertTrue(
            ClipboardOwnership.shouldClear(
                readable = false,
                currentDigest = digest("something else entirely"),
                ours = ours,
            )
        )
    }

    @Test
    fun `a truncated digest is not ours even though it is a prefix of ours`() {
        assertFalse(
            ClipboardOwnership.shouldClear(
                readable = true,
                currentDigest = ours.copyOf(16),
                ours = ours,
            )
        )
    }

    @Test
    fun `an empty digest is not ours`() {
        assertFalse(
            ClipboardOwnership.shouldClear(readable = true, currentDigest = ByteArray(0), ours = ours)
        )
    }

    private fun digest(text: String): ByteArray = sha256(text.encodeToByteArray())
}
