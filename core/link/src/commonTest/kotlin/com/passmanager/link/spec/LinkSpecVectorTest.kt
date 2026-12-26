package com.passmanager.link.spec

import com.passmanager.crypto.Secret
import com.passmanager.crypto.ecdh.X25519
import com.passmanager.domain.item.SecretText
import com.passmanager.link.DesktopLink
import com.passmanager.link.PhoneLink
import com.passmanager.link.hex
import com.passmanager.link.noise.NkHandshake
import com.passmanager.link.noise.Sas
import com.passmanager.link.qr.Base64Url
import com.passmanager.link.qr.LinkQr
import com.passmanager.link.toHex
import com.passmanager.link.wire.Capability
import com.passmanager.link.wire.Decoded
import com.passmanager.link.wire.DeniedCode
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.ErrorCode
import com.passmanager.link.wire.FrameReader
import com.passmanager.link.wire.Framing
import com.passmanager.link.wire.Item
import com.passmanager.link.wire.LinkMsg
import com.passmanager.link.wire.Payload
import com.passmanager.link.wire.PayloadCodec
import com.passmanager.testing.TestData
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Pins docs/spec/link.md to the Kotlin implementation via the fixtures in fixtures/link/.
// Runs on every KMP target (JVM, Android host, iOS) using embedded fixture JSON.
class LinkSpecVectorTest {

    private val json = Json { ignoreUnknownKeys = false }

    @Test
    fun `R-LINK-03 every message encodes to the bytes in the spec and decodes back`() {
        val fixture = json.decodeFromString<MessagesFixture>(vector("messages.json"))
        val expectedByName: Map<String, LinkMsg> = mapOf(
            "hello_default" to LinkMsg.Hello(),
            "hello_resume_and_caps" to LinkMsg.Hello(resume = "abc123", caps = listOf("v2")),
            "hello_name" to LinkMsg.Hello(name = "Galaxy A57"),
            "hello_ack_verify_default" to LinkMsg.HelloAck(verify = true),
            "hello_ack_resume_custom" to LinkMsg.HelloAck(verify = false, heartbeatSec = 15, pageBytes = 16_384),
            "verify" to LinkMsg.Verify(code = "274913"),
            "verify_result_ok" to LinkMsg.VerifyResult(ok = true, attemptsLeft = 2),
            "verify_result_fail" to LinkMsg.VerifyResult(ok = false, attemptsLeft = 1),
            "confirmed" to LinkMsg.Confirmed,
            "session_ready" to LinkMsg.SessionReady(resume = "res_token_01", idleSec = 600),
            "list_items" to LinkMsg.ListItems,
            "item_page_empty" to LinkMsg.ItemPage(seq = 0, last = true, items = emptyList()),
            "item_page_entries" to LinkMsg.ItemPage(
                seq = 0,
                last = true,
                items = listOf(
                    Item(id = "id-1", title = "GitHub", username = "ayse", url = "https://github.com", category = "login"),
                    Item(id = "id-2", title = "Demo Bank", username = "", url = "", category = "bank"),
                ),
            ),
            "get_password" to LinkMsg.GetPassword(req = 1, id = "id-1"),
            "denied_user" to LinkMsg.Denied(req = 1, code = DeniedCode.User),
            "denied_rate_limited" to LinkMsg.Denied(req = 2, code = DeniedCode.RateLimited),
            "ping" to LinkMsg.Ping,
            "pong" to LinkMsg.Pong,
            "locked" to LinkMsg.Locked,
            "bye_idle" to LinkMsg.Bye(reason = "idle"),
            "error_unsupported" to LinkMsg.Error(code = ErrorCode.Unsupported),
            "hello_caps_entry" to LinkMsg.Hello(caps = listOf(Capability.WholeEntry)),
            "hello_ack_caps_entry" to LinkMsg.HelloAck(verify = true, heartbeatSec = 10, caps = listOf(Capability.WholeEntry)),
            "item_page_without_password" to LinkMsg.ItemPage(
                seq = 0,
                last = true,
                items = listOf(Item(id = "id-3", title = "Personal Visa", category = "card", hasPassword = false)),
            ),
            "get_entry" to LinkMsg.GetEntry(req = 3, id = "id-3"),
            "entry_coming" to LinkMsg.EntryComing(req = 3, bytes = 25, previousPasswords = 1, attachments = 2),
            "denied_too_large" to LinkMsg.Denied(req = 3, code = DeniedCode.TooLarge),
        )
        assertEquals(expectedByName.keys, fixture.messages.map { it.name }.toSet())

        for (entry in fixture.messages) {
            val msg = requireNotNull(expectedByName[entry.name]) { "missing message mapping for ${entry.name}" }
            val encoded = PayloadCodec.encode(msg)
            assertEquals(entry.kind, encoded[0].toInt() and 0xff, entry.name)
            assertEquals(entry.json, encoded.copyOfRange(1, encoded.size).decodeToString(), entry.name)
            assertEquals(entry.hex, encoded.toHex(), entry.name)

            val decoded = assertIs<Decoded.Ok>(PayloadCodec.decode(Secret.of(hex(entry.hex))), entry.name)
            val decodedMsg = assertIs<Payload.Message>(decoded.payload, entry.name).message
            assertEquals(msg, decodedMsg, entry.name)
        }

        for (secretVec in fixture.secretFrames) {
            val passwordBytes = hex(secretVec.passwordHex)
            assertEquals(secretVec.passwordUtf8, passwordBytes.decodeToString(), secretVec.name)
            val encoded = Secret.of(passwordBytes).use { PayloadCodec.encodeSecret(secretVec.req, it) }
            assertEquals(secretVec.kind, encoded[0].toInt() and 0xff, secretVec.name)
            assertEquals(secretVec.hex, encoded.toHex(), secretVec.name)

            val decoded = assertIs<Decoded.Ok>(PayloadCodec.decode(Secret.of(hex(secretVec.hex))), secretVec.name)
            val frame = assertIs<Payload.SecretFrame>(decoded.payload, secretVec.name)
            assertEquals(secretVec.req, frame.req, secretVec.name)
            assertContentEquals(passwordBytes, frame.password.toByteArray(), secretVec.name)
            frame.password.destroy()
        }
    }

    @Test
    fun `R-LINK-03 frames match the spec`() {
        val fixture = json.decodeFromString<FramesFixture>(vector("frames.json"))

        for (entry in fixture.valid) {
            val payload = hex(entry.payloadHex)
            val framed = Framing.encode(payload)
            assertEquals(entry.frameHex, framed.toHex(), entry.name)

            val reader = FrameReader()
            val outcome = assertIs<FrameReader.Outcome.Frames>(reader.feed(hex(entry.frameHex)), entry.name)
            assertEquals(1, outcome.frames.size, entry.name)
            assertContentEquals(payload, outcome.frames.single(), entry.name)
            assertEquals(0, reader.buffered, entry.name)
        }

        for (bad in fixture.malformed) {
            val reader = FrameReader()
            assertIs<FrameReader.Outcome.Malformed>(reader.feed(hex(bad.wireHex)), bad.name)
        }
    }

    @Test
    fun `R-LINK-03 the phone binds its handshake to the spec's prologue`() {
        val v = json.decodeFromString<HandshakeFixture>(vector("handshake.json"))
        val parsed = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(v.qrText, QrNow))
        val phone = PhoneLink(parsed.qr, parsed.text, now = QrNow * 1000)
        val sent = phone.start(QrNow * 1000).filterIsInstance<PhoneLink.Output.Send>().single().bytes
        val message1 = sent.copyOfRange(Framing.HeaderSize, sent.size)

        fun responderOpens(prologue: String): Boolean = Secret.of(hex(v.responderStaticPrivateHex)).use { static ->
            val responder = NkHandshake.responder(static, prologue.encodeToByteArray())
            val payload = responder.readMessage(message1)
            responder.destroy()
            payload?.destroy()
            payload != null
        }

        assertTrue(responderOpens(v.prologueText))
        assertFalse(responderOpens(v.qrText))
    }

    @Test
    fun `R-LINK-03 the desktop binds its handshake to the spec's prologue`() {
        fun desktopAnswers(prologue: (qrText: String) -> String): Boolean {
            val desktop = DesktopLink("home-pc", listOf("192.168.1.20"), 48792, now = QrNow * 1000)
            val qr = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(desktop.qrText, QrNow)).qr
            desktop.accept(1, QrNow * 1000)
            val initiator = NkHandshake.initiator(qr.staticKey(), prologue(desktop.qrText).encodeToByteArray())
            val message1 = assertNotNull(initiator.writeMessage(ByteArray(0)))
            initiator.destroy()
            val outputs = desktop.receive(1, Framing.encode(message1), QrNow * 1000)
            desktop.end(QrNow * 1000)
            return outputs.any { it is DesktopLink.Output.Send }
        }

        assertTrue(desktopAnswers { "pmlink/2$it" })
        assertFalse(desktopAnswers { it })
    }

    @Test
    fun `R-LINK-03 a whole entry is cut into the parts in the spec and read back`() {
        for (vec in json.decodeFromString<MessagesFixture>(vector("messages.json")).entries) {
            val values = vec.fields.map { EntryFields.Value(assertNotNull(EntryField.of(it.code)), SecretText.of(it.utf8)) }
            val body = PayloadCodec.encodeEntry(EntryFields(values, previousPasswords = 0, attachments = 0))
            assertEquals(vec.bodyHex, body.toHex(), vec.name)
            val cuts = listOf(0 to vec.cutAt, vec.cutAt to body.size)
            assertEquals(vec.partHexes, cuts.map { (from, to) -> PayloadCodec.encodeEntryPart(vec.req, body, from, to).toHex() }, vec.name)

            val parts = vec.partHexes.map { part ->
                val decoded = assertIs<Decoded.Ok>(PayloadCodec.decode(Secret.of(hex(part))), vec.name)
                assertIs<Payload.EntryPart>(decoded.payload).also { assertEquals(vec.req, it.req) }.bytes.toByteArray()
            }
            val read = assertNotNull(PayloadCodec.decodeEntry(Secret.of(parts.reduce(ByteArray::plus))))
            assertEquals(values.map { it.field to it.text }, read.map { it.field to it.text })
        }
    }

    @Test
    fun `R-LINK-03 the handshake with fixed keys matches the spec byte for byte`() {
        val v = json.decodeFromString<HandshakeFixture>(vector("handshake.json"))

        assertEquals(NkHandshake.ProtocolName, v.protocolName)
        assertEquals("pmlink/2" + v.qrText, v.prologueText)
        assertEquals(v.prologueHex, v.prologueText.encodeToByteArray().toHex())

        val respStaticPriv = hex(v.responderStaticPrivateHex)
        val respStaticPub = X25519.publicKey(Secret.of(respStaticPriv))
        assertEquals(v.responderStaticPublicHex, respStaticPub.toHex())
        assertEquals(v.responderStaticPublicBase64Url, Base64Url.encode(respStaticPub))

        val initEphPriv = hex(v.initiatorEphemeralPrivateHex)
        val respEphPriv = hex(v.responderEphemeralPrivateHex)
        assertEquals(v.initiatorEphemeralPublicHex, X25519.publicKey(Secret.of(initEphPriv)).toHex())
        assertEquals(v.responderEphemeralPublicHex, X25519.publicKey(Secret.of(respEphPriv)).toHex())

        val prologue = hex(v.prologueHex)
        val initiator = NkHandshake.initiator(respStaticPub, prologue, ephemeral = Secret.of(initEphPriv))
        val responder = NkHandshake.responder(Secret.of(respStaticPriv), prologue, ephemeral = Secret.of(respEphPriv))

        val msg1 = assertNotNull(initiator.writeMessage(ByteArray(0)))
        assertEquals(v.message1Hex, msg1.toHex())
        assertEquals(v.message1FramedHex, Framing.encode(msg1).toHex())
        assertEquals(0, assertNotNull(responder.readMessage(msg1)).toByteArray().size)

        val msg2 = assertNotNull(responder.writeMessage(ByteArray(0)))
        assertEquals(v.message2Hex, msg2.toHex())
        assertEquals(v.message2FramedHex, Framing.encode(msg2).toHex())
        assertEquals(0, assertNotNull(initiator.readMessage(msg2)).toByteArray().size)

        assertTrue(initiator.isComplete && responder.isComplete)
        assertEquals(v.handshakeHashHex, initiator.handshakeHash.toHex())
        assertEquals(v.handshakeHashHex, responder.handshakeHash.toHex())

        val initKeys = initiator.split()
        val respKeys = responder.split()

        val helloPlain = PayloadCodec.encode(LinkMsg.Hello())
        assertEquals(v.firstInitiatorToResponder.plaintextHex, helloPlain.toHex())
        val helloCipher = initKeys.encrypt(helloPlain)
        assertEquals(v.firstInitiatorToResponder.ciphertextHex, helloCipher.toHex())
        assertEquals(v.firstInitiatorToResponder.framedHex, Framing.encode(helloCipher).toHex())
        val helloOpened = assertNotNull(respKeys.decrypt(helloCipher))
        assertEquals(v.firstInitiatorToResponder.plaintextHex, helloOpened.toByteArray().toHex())
        helloOpened.destroy()

        val ackPlain = PayloadCodec.encode(LinkMsg.HelloAck(verify = true))
        assertEquals(v.firstResponderToInitiator.plaintextHex, ackPlain.toHex())
        val ackCipher = respKeys.encrypt(ackPlain)
        assertEquals(v.firstResponderToInitiator.ciphertextHex, ackCipher.toHex())
        assertEquals(v.firstResponderToInitiator.framedHex, Framing.encode(ackCipher).toHex())
        val ackOpened = assertNotNull(initKeys.decrypt(ackCipher))
        assertEquals(v.firstResponderToInitiator.plaintextHex, ackOpened.toByteArray().toHex())
        ackOpened.destroy()

        initKeys.destroy()
        respKeys.destroy()

        val sas = Sas.from(hex(v.handshakeHashHex), v.sas.code)
        assertEquals(v.sas.digits, sas)
        assertEquals(v.sas.display, Sas.display(sas))
    }

    @Test
    fun `R-LINK-03 QR texts parse as the spec says`() {
        val fixture = json.decodeFromString<QrFixture>(vector("qr.json"))

        for (entry in fixture.valid) {
            val parsed = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(entry.text, entry.now), entry.name)
            assertEquals(entry.text, parsed.text, entry.name)
            assertEquals(entry.expected.v, parsed.qr.v, entry.name)
            assertEquals(entry.expected.ips, parsed.qr.ips, entry.name)
            assertEquals(entry.expected.port, parsed.qr.port, entry.name)
            assertEquals(entry.expected.spk, parsed.qr.spk, entry.name)
            assertEquals(entry.expected.spkHex, parsed.qr.staticKey().toHex(), entry.name)
            assertEquals(entry.expected.name, parsed.qr.name, entry.name)
            assertEquals(entry.expected.exp, parsed.qr.exp, entry.name)
            if (entry.canonical) {
                assertEquals(entry.text, parsed.qr.encode(), entry.name)
            }
        }

        for (entry in fixture.rejected) {
            val parsed = assertIs<LinkQr.Parsed.Invalid>(LinkQr.parse(entry.text, entry.now), entry.name)
            val expectedFault = entry.fault?.let { LinkQr.Fault.valueOf(it) }
            assertEquals(expectedFault, parsed.fault, entry.name)
        }
    }

    @Test
    fun `R-LINK-04 a QR with an unsupported version is refused`() {
        val fixture = json.decodeFromString<QrFixture>(vector("qr.json"))
        val wrongVersionCases = fixture.rejected.filter { it.fault == LinkQr.Fault.WrongVersion.name }
        assertTrue(wrongVersionCases.isNotEmpty(), "qr.json must contain WrongVersion vectors")

        for (entry in wrongVersionCases) {
            val parsed = assertIs<LinkQr.Parsed.Invalid>(LinkQr.parse(entry.text, entry.now), entry.name)
            assertEquals(LinkQr.Fault.WrongVersion, parsed.fault, entry.name)
        }
    }

    private fun vector(name: String): String =
        TestData.fixture("link/$name").decodeToString()
}

@Serializable
private data class MessagesFixture(
    val messages: List<MessageVector>,
    val secretFrames: List<SecretFrameVector>,
    val entries: List<EntryVector>,
)

@Serializable
private data class EntryVector(
    val name: String,
    val req: Int,
    val fields: List<FieldVector>,
    val bodyHex: String,
    val cutAt: Int,
    val partHexes: List<String>,
)

@Serializable
private data class FieldVector(val code: Byte, val utf8: String)

@Serializable
private data class MessageVector(
    val name: String,
    val kind: Int,
    val json: String,
    val hex: String,
)

@Serializable
private data class SecretFrameVector(
    val name: String,
    val kind: Int,
    val req: Int,
    val passwordUtf8: String,
    val passwordHex: String,
    val hex: String,
)

@Serializable
private data class FramesFixture(
    val valid: List<FrameVector>,
    val malformed: List<MalformedFrameVector>,
)

@Serializable
private data class FrameVector(
    val name: String,
    val payloadHex: String,
    val frameHex: String,
)

@Serializable
private data class MalformedFrameVector(
    val name: String,
    val wireHex: String,
)

/** Seconds; handshake.json's QR expires 300 s later. */
private const val QrNow = 1_800_000_000L

@Serializable
private data class HandshakeFixture(
    val protocolName: String,
    val qrText: String,
    val prologueText: String,
    val prologueHex: String,
    val responderStaticPrivateHex: String,
    val responderStaticPublicHex: String,
    val responderStaticPublicBase64Url: String,
    val initiatorEphemeralPrivateHex: String,
    val initiatorEphemeralPublicHex: String,
    val responderEphemeralPrivateHex: String,
    val responderEphemeralPublicHex: String,
    val message1Hex: String,
    val message1FramedHex: String,
    val message2Hex: String,
    val message2FramedHex: String,
    val handshakeHashHex: String,
    val initiatorToResponderKeyHex: String,
    val responderToInitiatorKeyHex: String,
    val firstInitiatorToResponder: TransportVector,
    val firstResponderToInitiator: TransportVector,
    val sas: SasVector,
)

@Serializable
private data class TransportVector(
    val description: String,
    val plaintextHex: String,
    val ciphertextHex: String,
    val framedHex: String,
)

@Serializable
private data class SasVector(
    val salt: String,
    val code: String,
    val digits: String,
    val display: String,
)

@Serializable
private data class QrFixture(
    val valid: List<ValidQrVector>,
    val rejected: List<RejectedQrVector>,
)

@Serializable
private data class ValidQrVector(
    val name: String,
    val now: Long,
    val text: String,
    val canonical: Boolean,
    val expected: ExpectedQr,
)

@Serializable
private data class ExpectedQr(
    val v: Int,
    val ips: List<String>,
    val port: Int,
    val spk: String,
    val spkHex: String,
    val name: String,
    val exp: Long,
)

@Serializable
private data class RejectedQrVector(
    val name: String,
    val now: Long,
    val text: String,
    val fault: String?,
)
