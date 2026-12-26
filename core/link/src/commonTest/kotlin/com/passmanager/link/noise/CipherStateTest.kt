package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CipherStateTest {

    private val nothing = ByteArray(0)
    private val frame = "hunter2".encodeToByteArray()

    @Test
    fun `R-LINK-12 a link whose keys were erased sends nothing and opens nothing`() {
        val state = CipherState().apply { initializeKey(Secret.of(ByteArray(32) { 7 })) }
        state.destroy()
        assertFailsWith<IllegalStateException> { state.encryptWithAd(nothing, frame) }
        assertNull(state.decryptWithAd(nothing, frame))
    }

    @Test
    fun `R-LINK-01 before the first key the handshake passes bytes through`() {
        assertContentEquals(frame, CipherState().encryptWithAd(nothing, frame))
    }
}
