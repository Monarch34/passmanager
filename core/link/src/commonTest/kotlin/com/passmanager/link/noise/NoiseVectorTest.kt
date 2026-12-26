package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import com.passmanager.crypto.ecdh.X25519
import com.passmanager.link.hex
import com.passmanager.link.toHex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `Noise_NK_25519_AESGCM_SHA256` against the published cacophony vector, on every target.
 *
 * Fixed ephemerals and a fixed static, a prologue, two handshake messages with payloads,
 * the resulting handshake hash, and four transport messages alternating direction. If this
 * passes on the JVM, Android and iOS, the three implementations of the primitives beneath
 * it agree with the specification and therefore with each other — which is the property a
 * phone and a desktop depend on.
 */
class NoiseVectorTest {

    private val prologue = hex("4a6f686e2047616c74")
    private val initEphemeral = hex("893e28b9dc6ca8d611ab664754b8ceb7bac5117349a4439a6b0569da977c464a")
    private val initRemoteStatic = hex("31e0303fd6418d2f8c0e78b91f22e8caed0fbe48656dcf4767e4834f701b8f62")
    private val respStatic = hex("4a3acbfdb163dec651dfa3194dece676d437029c62a408b4c5ea9114246e4893")
    private val respEphemeral = hex("bbdb4cdbd309f1a1f2e1456967fe288cadd6f712d65dc7b7793d5e63da6b375b")
    private val handshakeHash = "f8a87aa8add4fea6e33365b89637486c2f6564546ce29d1df9ce9abf78c507d7"

    private val payloads = listOf(
        "4c756477696720766f6e204d69736573",
        "4d757272617920526f746862617264",
        "462e20412e20486179656b",
        "4361726c204d656e676572",
        "4a65616e2d426170746973746520536179",
        "457567656e2042f6686d20766f6e2042617765726b",
    )
    private val ciphertexts = listOf(
        "ca35def5ae56cec33dc2036731ab14896bc4c75dbb07a61f879f8e3afa4c794475ab4d66d222457dd414bc5f296bc7b4078cc7d72af5192628b68bca7d28844b",
        "95ebc60d2b1fa672c1f46a8aa265ef51bfe38e7ccb39ec5be34069f14480884303c7d89310502baa8299520ba451624c3c0492e2698f8d457c32400b91fd8a",
        "304f70c37c93573099228016d54cb15213af94eb598d1b17df1153",
        "a1bf6c954529f29b31d8ae9f67d2c18dbd332aa1a0918690c6d80b",
        "2e8f3e51888360b2b2d83a64dde9943c7dd3c5e84ac7c4b4e2d5cfc025b6c854d3",
        "8498bf41212a8b87c9eeb408274c75b3558fd0530865b5a7932d4b3af812d85b3df27e6f33",
    )

    @Test
    fun `the vector's static keys agree`() {
        assertEquals(initRemoteStatic.toHex(), X25519.publicKey(Secret.of(respStatic)).toHex())
    }

    @Test
    fun `R-LINK-01 handshake and transport match the published vector`() {
        val initiator = NkHandshake.initiator(initRemoteStatic, prologue, ephemeral = Secret.of(initEphemeral))
        val responder = NkHandshake.responder(Secret.of(respStatic), prologue, ephemeral = Secret.of(respEphemeral))

        val message1 = assertNotNull(initiator.writeMessage(hex(payloads[0])))
        assertEquals(ciphertexts[0], message1.toHex())
        assertEquals(payloads[0], assertNotNull(responder.readMessage(message1)).toByteArray().toHex())

        val message2 = assertNotNull(responder.writeMessage(hex(payloads[1])))
        assertEquals(ciphertexts[1], message2.toHex())
        assertEquals(payloads[1], assertNotNull(initiator.readMessage(message2)).toByteArray().toHex())

        assertTrue(initiator.isComplete && responder.isComplete)
        assertEquals(handshakeHash, initiator.handshakeHash.toHex())
        assertEquals(handshakeHash, responder.handshakeHash.toHex())
        assertEquals(respEphemeral.let { X25519.publicKey(Secret.of(it)).toHex() }, initiator.remoteEphemeral!!.toHex())

        val initiatorKeys = initiator.split()
        val responderKeys = responder.split()

        // Transport messages alternate, the initiator first.
        for (i in 2 until payloads.size) {
            val (sender, receiver) = if (i % 2 == 0) initiatorKeys to responderKeys else responderKeys to initiatorKeys
            val frame = sender.encrypt(hex(payloads[i]))
            assertEquals(ciphertexts[i], frame.toHex(), "message $i")
            assertEquals(payloads[i], assertNotNull(receiver.decrypt(frame)).toByteArray().toHex(), "message $i")
        }
    }

    @Test
    fun `a tampered handshake message fails and spends the state`() {
        val initiator = NkHandshake.initiator(initRemoteStatic, prologue, ephemeral = Secret.of(initEphemeral))
        val responder = NkHandshake.responder(Secret.of(respStatic), prologue, ephemeral = Secret.of(respEphemeral))
        val message1 = assertNotNull(initiator.writeMessage(ByteArray(0)))
        message1[40] = (message1[40].toInt() xor 1).toByte()
        assertNull(responder.readMessage(message1))
        assertTrue(!responder.isComplete)
    }

    @Test
    fun `a different prologue on one side fails the handshake`() {
        val initiator = NkHandshake.initiator(initRemoteStatic, prologue)
        val responder = NkHandshake.responder(Secret.of(respStatic), prologue + byteArrayOf(0))
        val message1 = assertNotNull(initiator.writeMessage(ByteArray(0)))
        assertNull(responder.readMessage(message1))
    }

    @Test
    fun `R-LINK-02 replayed reordered and altered transport frames fail without moving the counter`() {
        val initiator = NkHandshake.initiator(initRemoteStatic, prologue)
        val responder = NkHandshake.responder(Secret.of(respStatic), prologue)
        assertNotNull(responder.readMessage(assertNotNull(initiator.writeMessage(ByteArray(0)))))
        assertNotNull(initiator.readMessage(assertNotNull(responder.writeMessage(ByteArray(0)))))
        val a = initiator.split()
        val b = responder.split()

        val first = a.encrypt("one".encodeToByteArray())
        val second = a.encrypt("two".encodeToByteArray())

        assertNull(b.decrypt(second), "out of order")
        assertEquals("one", assertNotNull(b.decrypt(first)).toByteArray().decodeToString())
        assertNull(b.decrypt(first), "replay")
        val altered = second.copyOf().also { it[3] = (it[3].toInt() xor 1).toByte() }
        assertNull(b.decrypt(altered), "altered")
        assertEquals("two", assertNotNull(b.decrypt(second)).toByteArray().decodeToString())
    }

    @Test
    fun `a small-order remote static key is refused`() {
        val initiator = NkHandshake.initiator(ByteArray(32), prologue)
        assertNull(initiator.writeMessage(ByteArray(0)))
    }

    @Test
    fun `a short message is refused`() {
        val responder = NkHandshake.responder(Secret.of(respStatic), prologue)
        assertNull(responder.readMessage(ByteArray(47)))
    }
}
