package com.passmanager.items.attachments

import com.passmanager.crypto.Secret
import com.passmanager.vault.Attachment
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A picked file is wiped when the last of those holding it lets go, not when the editor does
 * (R-ATTACH-06): Back can close the editor while Save is still sealing what it held.
 */
class PendingAttachmentTest {

    private fun picked(bytes: ByteArray) =
        PendingAttachment(Attachment("picked-1", "wifi-card.txt", "text/plain", bytes.size.toLong(), 0, null), Secret.adopt(bytes))

    @Test
    fun `R-ATTACH-06 a file the editor lets go of during a save stays whole for the save and is wiped after it`() {
        val bytes = byteArrayOf(4, 4, 1, 7)
        val file = picked(bytes)

        assertTrue(file.hold(), "the save takes it")
        file.discard()
        file.discard()

        assertContentEquals(byteArrayOf(4, 4, 1, 7), file.whileHeld { it.toByteArray() })

        file.release()

        assertNull(file.whileHeld { it.toByteArray() })
        assertTrue(bytes.all { it == 0.toByte() }, "wiped once nothing holds it")
    }

    @Test
    fun `R-ATTACH-06 a file the editor lets go of with nothing else holding it is wiped at once`() {
        val bytes = byteArrayOf(4, 4, 1, 7)
        val file = picked(bytes)

        file.discard()

        assertTrue(bytes.all { it == 0.toByte() })
        assertTrue(!file.hold(), "nothing can take it afterwards")
    }
}
