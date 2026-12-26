package com.passmanager.link.fuzz

import com.passmanager.crypto.Secret
import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkHarness
import com.passmanager.link.PhoneLink
import com.passmanager.link.hex
import com.passmanager.link.noise.NkHandshake
import com.passmanager.link.noise.TransportKeys
import com.passmanager.link.qr.LinkQr
import com.passmanager.link.wire.Decoded
import com.passmanager.link.wire.FrameReader
import com.passmanager.link.wire.Framing
import com.passmanager.link.wire.Item
import com.passmanager.link.wire.LinkMsg
import com.passmanager.link.wire.Payload
import com.passmanager.link.wire.PayloadCodec
import com.passmanager.testing.Mutator
import com.passmanager.testing.TestData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal class LinkFuzzTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `R-LINK-05 FrameReader rejects damaged input with a typed result`() {
        val framesFixture = json.decodeFromString<FuzzFramesFixture>(vector("frames.json"))
        val handshakeFixture = json.decodeFromString<FuzzHandshakeFixture>(vector("handshake.json"))
        val seeds = framesFixture.valid.map { hex(it.frameHex) } +
            framesFixture.malformed.map { hex(it.wireHex) } +
            listOf(
                hex(handshakeFixture.message1FramedHex),
                hex(handshakeFixture.message2FramedHex),
                hex(handshakeFixture.firstInitiatorToResponder.framedHex),
                hex(handshakeFixture.firstResponderToInitiator.framedHex),
            )
        val seed = TestData.FuzzSeed xor 0x01L
        val mutator = Mutator(seed)
        val lengthOffsets = intArrayOf(0)

        repeat(TestData.FuzzIterations) { i ->
            val base = seeds[mutator.random.nextInt(seeds.size)]
            val input = mutator.mutate(
                seedInput = base,
                maxLengthBoundary = Framing.MaxFrame,
                lengthFieldOffsets = lengthOffsets,
            )
            val chunks = mutator.splitChunks(input)
            val reader = FrameReader()
            var poisoned = false
            for (chunk in chunks) {
                val outcome = try {
                    reader.feed(chunk)
                } catch (t: Throwable) {
                    failCrash("FrameReader", seed, i, input, t)
                }
                when (outcome) {
                    is FrameReader.Outcome.Frames -> {
                        assertTrue(!poisoned, "poisoned FrameReader returned Frames (seed=$seed iter=$i)")
                        assertTrue(
                            reader.buffered <= Framing.HeaderSize + Framing.MaxFrame,
                            "FrameReader buffered ${reader.buffered} bytes (seed=$seed iter=$i)",
                        )
                    }
                    FrameReader.Outcome.Malformed -> poisoned = true
                }
            }
        }
    }

    @Test
    fun `R-LINK-05 PayloadCodec kind 1 LinkMsg rejects damaged input with a typed result`() {
        val fixture = json.decodeFromString<FuzzMessagesFixture>(vector("messages.json"))
        val seeds = fixture.messages.map { hex(it.hex) }
        val seed = TestData.FuzzSeed xor 0x02L
        val mutator = Mutator(seed)

        repeat(TestData.FuzzIterations) { i ->
            val input = mutator.mutateMessage(seeds[mutator.random.nextInt(seeds.size)])
            val decoded = try {
                Secret.of(input).use { PayloadCodec.decode(it) }
            } catch (t: Throwable) {
                failCrash("PayloadCodec(kind=1)", seed, i, input, t)
            }
            cleanupDecoded(decoded)
        }
    }

    @Test
    fun `R-LINK-05 PayloadCodec kind 2 SecretFrame rejects damaged input with a typed result`() {
        val fixture = json.decodeFromString<FuzzMessagesFixture>(vector("messages.json"))
        val seeds = fixture.secretFrames.map { hex(it.hex) }
        val seed = TestData.FuzzSeed xor 0x03L
        val mutator = Mutator(seed)
        val reqOffsets = intArrayOf(1)

        repeat(TestData.FuzzIterations) { i ->
            val base = seeds[mutator.random.nextInt(seeds.size)]
            val input = mutator.mutate(
                seedInput = base,
                maxLengthBoundary = PayloadCodec.MaxPasswordBytes,
                lengthFieldOffsets = reqOffsets,
            )
            val decoded = try {
                Secret.of(input).use { PayloadCodec.decode(it) }
            } catch (t: Throwable) {
                failCrash("PayloadCodec(kind=2)", seed, i, input, t)
            }
            cleanupDecoded(decoded)
        }
    }

    @Test
    fun `R-LINK-05 an entry's fields reject damaged input with a typed result`() {
        val bodies = json.decodeFromString<FuzzMessagesFixture>(vector("messages.json")).entries.map { hex(it.bodyHex) }
        val seed = TestData.FuzzSeed xor 0x0BL
        val mutator = Mutator(seed)

        repeat(TestData.FuzzIterations) { i ->
            val input = mutator.mutate(bodies[mutator.random.nextInt(bodies.size)], PayloadCodec.MaxEntryBytes, lengthFieldOffsets = intArrayOf(1))
            val values = try {
                Secret.of(input).use { PayloadCodec.decodeEntry(it) }
            } catch (t: Throwable) {
                failCrash("PayloadCodec.decodeEntry", seed, i, input, t)
            }
            values?.forEach { it.text.destroy() }
        }
    }

    @Test
    fun `R-LINK-05 LinkQr parse rejects damaged input with a typed result`() {
        val fixture = json.decodeFromString<FuzzQrFixture>(vector("qr.json"))
        val seeds = (fixture.valid.map { it.text to it.now } + fixture.rejected.map { it.text to it.now })
            .map { (text, now) -> text.encodeToByteArray() to now }
        val seed = TestData.FuzzSeed xor 0x04L
        val mutator = Mutator(seed, maxSize = LinkQr.MaxTextLength * 2)

        repeat(TestData.FuzzIterations) { i ->
            val (baseBytes, now) = seeds[mutator.random.nextInt(seeds.size)]
            val mutatedBytes = mutator.mutate(
                seedInput = baseBytes,
                maxLengthBoundary = LinkQr.MaxTextLength,
            )
            val text = mutatedBytes.decodeToString()
            val parsed = try {
                LinkQr.parse(text, now)
            } catch (t: Throwable) {
                failCrash("LinkQr.parse", seed, i, mutatedBytes, t)
            }
            when (parsed) {
                is LinkQr.Parsed.Valid -> {
                    // Valid QR must also produce its static key without throwing.
                    try {
                        parsed.qr.staticKey()
                    } catch (t: Throwable) {
                        failCrash("LinkQr.staticKey", seed, i, mutatedBytes, t)
                    }
                }
                is LinkQr.Parsed.Invalid -> Unit
            }
        }
    }

    @Test
    fun `R-LINK-05 LinkQr parse rejects a truncated quoted number`() {
        val input = hex("7b2276223a2231")
        val parsed = LinkQr.parse(input.decodeToString(), now = 1_800_000_000L)
        assertIs<LinkQr.Parsed.Invalid>(parsed)
    }

    @Test
    fun `R-LINK-05 NkHandshake responder readMessage rejects damaged input with a typed result`() {
        val v = json.decodeFromString<FuzzHandshakeFixture>(vector("handshake.json"))
        val respStaticPriv = hex(v.responderStaticPrivateHex)
        val respEphPriv = hex(v.responderEphemeralPrivateHex)
        val prologue = hex(v.prologueHex)
        val msg1Seed = hex(v.message1Hex)

        val seed = TestData.FuzzSeed xor 0x05L
        val mutator = Mutator(seed, maxSize = 4096)
        val count = maxOf(1, TestData.FuzzIterations / 5)

        repeat(count) { i ->
            val input = mutator.mutate(
                seedInput = msg1Seed,
                maxLengthBoundary = Framing.MaxFrame,
            )
            Secret.of(respStaticPriv).use { staticKey ->
                val responder = NkHandshake.responder(
                    static = staticKey,
                    prologue = prologue,
                    ephemeral = Secret.of(respEphPriv),
                )
                try {
                    val result = try {
                        responder.readMessage(input)
                    } catch (t: Throwable) {
                        failCrash("NkHandshake.responder.readMessage", seed, i, input, t)
                    }
                    result?.destroy()
                } finally {
                    responder.destroy()
                }
            }
        }
    }

    @Test
    fun `R-LINK-05 NkHandshake initiator readMessage rejects damaged input with a typed result`() {
        val v = json.decodeFromString<FuzzHandshakeFixture>(vector("handshake.json"))
        val respStaticPub = hex(v.responderStaticPublicHex)
        val initEphPriv = hex(v.initiatorEphemeralPrivateHex)
        val prologue = hex(v.prologueHex)
        val msg2Seed = hex(v.message2Hex)

        val seed = TestData.FuzzSeed xor 0x06L
        val mutator = Mutator(seed, maxSize = 4096)
        val count = maxOf(1, TestData.FuzzIterations / 5)

        repeat(count) { i ->
            val input = mutator.mutate(
                seedInput = msg2Seed,
                maxLengthBoundary = Framing.MaxFrame,
            )
            val initiator = NkHandshake.initiator(
                remoteStatic = respStaticPub,
                prologue = prologue,
                ephemeral = Secret.of(initEphPriv),
            )
            try {
                initiator.writeMessage(ByteArray(0))
                val result = try {
                    initiator.readMessage(input)
                } catch (t: Throwable) {
                    failCrash("NkHandshake.initiator.readMessage", seed, i, input, t)
                }
                result?.destroy()
            } finally {
                initiator.destroy()
            }
        }
    }

    @Test
    fun `R-LINK-05 DesktopLink receive rejects damaged input with a typed result`() {
        val handshakeFixture = json.decodeFromString<FuzzHandshakeFixture>(vector("handshake.json"))
        val seeds = listOf(
            hex(handshakeFixture.firstInitiatorToResponder.framedHex),
            hex(handshakeFixture.message1FramedHex),
        )
        val seed = TestData.FuzzSeed xor 0x07L
        val mutator = Mutator(seed, maxSize = 4096)
        val count = maxOf(1, TestData.FuzzIterations / 20)
        val sampleItems = listOf(
            Item(id = "id-1", title = "GitHub", username = "alice", url = "https://github.com", category = "login"),
        )

        repeat(count) { i ->
            val harness = LinkHarness().pair(sampleItems)
            val base = seeds[mutator.random.nextInt(seeds.size)]
            val input = mutator.mutate(
                seedInput = base,
                maxLengthBoundary = Framing.MaxFrame,
                lengthFieldOffsets = intArrayOf(0),
            )
            val outputs = try {
                harness.desktop.receive(harness.connectionId, input, harness.now)
            } catch (t: Throwable) {
                failCrash("DesktopLink.receive", seed, i, input, t)
            }
            for (output in outputs) {
                if (output is DesktopLink.Output.Password) output.password.destroy()
            }
            harness.desktop.end(harness.now)
            harness.phone.end(harness.now)
        }
    }

    @Test
    fun `R-LINK-05 PhoneLink receive rejects damaged input with a typed result`() {
        val handshakeFixture = json.decodeFromString<FuzzHandshakeFixture>(vector("handshake.json"))
        val seeds = listOf(
            hex(handshakeFixture.firstResponderToInitiator.framedHex),
            hex(handshakeFixture.message2FramedHex),
        )
        val seed = TestData.FuzzSeed xor 0x08L
        val mutator = Mutator(seed, maxSize = 4096)
        val count = maxOf(1, TestData.FuzzIterations / 20)
        val sampleItems = listOf(
            Item(id = "id-1", title = "GitHub", username = "alice", url = "https://github.com", category = "login"),
        )

        repeat(count) { i ->
            val harness = LinkHarness().pair(sampleItems)
            val base = seeds[mutator.random.nextInt(seeds.size)]
            val input = mutator.mutate(
                seedInput = base,
                maxLengthBoundary = Framing.MaxFrame,
                lengthFieldOffsets = intArrayOf(0),
            )
            try {
                harness.phone.receive(input, harness.now)
            } catch (t: Throwable) {
                failCrash("PhoneLink.receive", seed, i, input, t)
            }
            harness.desktop.end(harness.now)
            harness.phone.end(harness.now)
        }
    }

    // The fuzz above stops at the AEAD; these two get past it by being a real peer.

    @Test
    fun `R-LINK-05 PhoneLink answers anything a paired desktop sends with a typed result`() {
        val handshake = json.decodeFromString<FuzzHandshakeFixture>(vector("handshake.json"))
        // The fixture asks for "id-1"; the phone lists only ListedId, so that ask must be refused.
        val seeds = messageSeeds() + PayloadCodec.encode(LinkMsg.GetPassword(req = 7, id = RogueDesktop.ListedId)) +
            PayloadCodec.encode(LinkMsg.GetEntry(req = 8, id = RogueDesktop.ListedId))
        val seed = TestData.FuzzSeed xor 0x09L
        val mutator = Mutator(seed, maxSize = 4096)
        val count = maxOf(1, TestData.FuzzIterations / 20)
        var approvals = 0

        repeat(count) { i ->
            val desktop = RogueDesktop(handshake.qrText, hex(handshake.responderStaticPrivateHex))
            try {
                val stages = if (mutator.random.nextBoolean()) RogueDesktop.Stages else mutator.random.nextInt(RogueDesktop.Stages)
                desktop.pair(stages)
                repeat(1 + mutator.random.nextInt(3)) {
                    val base = seeds[mutator.random.nextInt(seeds.size)]
                    val input = if (mutator.random.nextBoolean()) base else mutator.mutateMessage(base)
                    val outputs = try {
                        desktop.send(input)
                    } catch (t: Throwable) {
                        failCrash("PhoneLink.receive(paired)", seed, i, input, t)
                    }
                    for (output in outputs) {
                        if (output is PhoneLink.Output.ApprovalRequested) {
                            assertEquals(RogueDesktop.ListedId, output.itemId, "approval for an unlisted item (seed=$seed iter=$i)")
                            approvals++
                        }
                    }
                }
            } finally {
                desktop.close()
            }
        }
        assertTrue(approvals > 0, "no request ever reached the approval prompt (seed=$seed)")
    }

    @Test
    fun `R-LINK-05 DesktopLink takes nothing from a phone that has not been verified`() {
        val seeds = messageSeeds()
        val seed = TestData.FuzzSeed xor 0x0AL
        val mutator = Mutator(seed, maxSize = 4096)
        val count = maxOf(1, TestData.FuzzIterations / 20)
        val now = 1_800_000_000_000L

        repeat(count) { i ->
            val desktop = DesktopLink("home-pc", listOf("192.168.1.20"), 48792, now = now)
            val qr = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(desktop.qrText, now / 1000)).qr
            desktop.accept(1, now)
            val initiator = NkHandshake.initiator(qr.staticKey(), ("pmlink/2" + desktop.qrText).encodeToByteArray())
            val first = assertNotNull(initiator.writeMessage(ByteArray(0)))
            val reply = desktop.receive(1, Framing.encode(first), now).filterIsInstance<DesktopLink.Output.Send>().single()
            assertNotNull(initiator.readMessage(singleFrame(reply.bytes))).destroy()
            val keys = initiator.split()
            initiator.destroy()
            try {
                if (mutator.random.nextBoolean()) {
                    desktop.receive(1, Framing.encode(keys.encrypt(PayloadCodec.encode(LinkMsg.Hello()))), now)
                }
                repeat(1 + mutator.random.nextInt(3)) {
                    val base = seeds[mutator.random.nextInt(seeds.size)]
                    val input = if (mutator.random.nextBoolean()) base else mutator.mutateMessage(base)
                    val outputs = try {
                        desktop.receive(1, Framing.encode(keys.encrypt(input)), now)
                    } catch (t: Throwable) {
                        failCrash("DesktopLink.receive(unverified)", seed, i, input, t)
                    }
                    for (output in outputs) {
                        when (output) {
                            is DesktopLink.Output.Password -> {
                                output.password.destroy()
                                fail("an unverified phone delivered a password (seed=$seed iter=$i)")
                            }
                            is DesktopLink.Output.Entry -> {
                                output.entry.destroy()
                                fail("an unverified phone delivered an entry (seed=$seed iter=$i)")
                            }
                            is DesktopLink.Output.Items, is DesktopLink.Output.ShowSas ->
                                fail("an unverified phone got ${output::class.simpleName} (seed=$seed iter=$i)")
                            else -> Unit
                        }
                    }
                }
            } finally {
                keys.destroy()
                desktop.end(now)
            }
        }
    }

    private fun messageSeeds(): List<ByteArray> {
        val fixture = json.decodeFromString<FuzzMessagesFixture>(vector("messages.json"))
        return (fixture.messages + fixture.secretFrames).map { hex(it.hex) } + fixture.entries.flatMap { it.partHexes }.map(::hex)
    }

    private fun cleanupDecoded(decoded: Decoded) {
        if (decoded is Decoded.Ok) {
            val payload = decoded.payload
            when (payload) {
                is Payload.SecretFrame -> payload.password.destroy()
                is Payload.EntryPart -> payload.bytes.destroy()
                is Payload.Message -> Unit
            }
        }
    }

    private fun failCrash(target: String, seed: Long, iteration: Int, input: ByteArray, error: Throwable): Nothing {
        fail(
            "$target threw ${error::class.simpleName}: ${error.message} " +
                "(seed=$seed iter=$iteration len=${input.size} hex=${Mutator.formatHex(input)})",
            error,
        )
    }

    private fun vector(name: String): String =
        TestData.fixture("link/$name").decodeToString()
}

private fun singleFrame(bytes: ByteArray): ByteArray =
    assertIs<FrameReader.Outcome.Frames>(FrameReader().feed(bytes)).frames.single()

/**
 * A desktop that holds the QR's private key: it runs the real handshake and pairing against a
 * real [PhoneLink], then sends whatever plaintext the test hands it, correctly encrypted.
 * Every frame the phone sends back is opened, so a password leaving unasked fails the test.
 */
private class RogueDesktop(qrText: String, staticPrivate: ByteArray) {
    private val now = 1_800_000_000_000L
    private val phone: PhoneLink
    private val keys: TransportKeys

    init {
        val parsed = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(qrText, now / 1000))
        phone = PhoneLink(parsed.qr, parsed.text, now = now)
        val first = phone.start(now).filterIsInstance<PhoneLink.Output.Send>().single()
        val responder = Secret.of(staticPrivate).use { static ->
            NkHandshake.responder(static, ("pmlink/2" + qrText).encodeToByteArray()).also {
                assertNotNull(it.readMessage(singleFrame(first.bytes))).destroy()
            }
        }
        val second = assertNotNull(responder.writeMessage(ByteArray(0)))
        keys = responder.split()
        responder.destroy()
        observe(phone.receive(Framing.encode(second), now))
    }

    /** Walks the phone through [stages] of: hello ack, code, SAS confirmed, session ready. */
    fun pair(stages: Int) {
        if (stages < 1) return
        val code = message(LinkMsg.HelloAck(verify = true))
            .filterIsInstance<PhoneLink.Output.ShowCode>().single().code
        if (stages < 2) return
        message(LinkMsg.Verify(code)).filterIsInstance<PhoneLink.Output.ConfirmSas>().single()
        if (stages < 3) return
        observe(phone.confirmSas(now))
        if (stages < 4) return
        message(LinkMsg.SessionReady(resume = "rogue", idleSec = 300))
            .filterIsInstance<PhoneLink.Output.SessionReady>().single()
        observe(phone.provideItems(listOf(Item(id = ListedId, title = "GitHub")), now))
    }

    fun send(plaintext: ByteArray): List<PhoneLink.Output> =
        observe(phone.receive(Framing.encode(keys.encrypt(plaintext)), now))

    fun close() {
        phone.end(now)
        keys.destroy()
    }

    private fun message(message: LinkMsg): List<PhoneLink.Output> = send(PayloadCodec.encode(message))

    private fun observe(outputs: List<PhoneLink.Output>): List<PhoneLink.Output> {
        for (output in outputs.filterIsInstance<PhoneLink.Output.Send>()) {
            val plain = assertNotNull(keys.decrypt(singleFrame(output.bytes)), "the phone sent a frame its peer cannot open")
            val decoded = plain.use { PayloadCodec.decode(it) }
            val payload = (decoded as? Decoded.Ok)?.payload
            if (payload is Payload.SecretFrame) {
                payload.password.destroy()
                fail("the phone sent a password nobody approved")
            }
        }
        return outputs
    }

    companion object {
        const val Stages = 4
        const val ListedId = "listed-1"
    }
}

/**
 * A kind-1 payload is a kind byte and JSON; half the time the JSON is damaged as JSON. Cut one
 * byte past the decoder's limit: a longer payload does not fit in a frame a peer can send.
 */
private fun Mutator.mutateMessage(base: ByteArray): ByteArray {
    val damaged = if (base.isNotEmpty() && base[0].toInt() == 1 && random.nextBoolean()) {
        byteArrayOf(base[0]) + mutateJson(base.copyOfRange(1, base.size))
    } else {
        mutate(base, maxLengthBoundary = PayloadCodec.MaxJsonBytes)
    }
    return damaged.copyOf(minOf(damaged.size, 1 + PayloadCodec.MaxJsonBytes + 1))
}

private fun Mutator.splitChunks(bytes: ByteArray): List<ByteArray> {
    if (bytes.isEmpty()) return listOf(ByteArray(0))
    val chunks = ArrayList<ByteArray>()
    var offset = 0
    while (offset < bytes.size) {
        if (random.nextInt(8) == 0) {
            chunks += ByteArray(0)
        }
        val remaining = bytes.size - offset
        val take = when (random.nextInt(4)) {
            0 -> 1
            1 -> minOf(remaining, 1 + random.nextInt(4))
            2 -> minOf(remaining, 1 + random.nextInt(maxOf(1, remaining)))
            else -> remaining
        }
        chunks += bytes.copyOfRange(offset, offset + take)
        offset += take
    }
    return chunks
}

@Serializable
private data class FuzzFramesFixture(
    val valid: List<FuzzFrameVector>,
    val malformed: List<FuzzMalformedFrameVector>,
)

@Serializable
private data class FuzzFrameVector(
    val frameHex: String,
)

@Serializable
private data class FuzzMalformedFrameVector(
    val wireHex: String,
)

@Serializable
private data class FuzzMessagesFixture(
    val messages: List<FuzzHexVector>,
    val secretFrames: List<FuzzHexVector>,
    val entries: List<FuzzEntryVector>,
)

@Serializable
private data class FuzzEntryVector(
    val bodyHex: String,
    val partHexes: List<String>,
)

@Serializable
private data class FuzzHexVector(
    val hex: String,
)

@Serializable
private data class FuzzQrFixture(
    val valid: List<FuzzQrEntry>,
    val rejected: List<FuzzQrEntry>,
)

@Serializable
private data class FuzzQrEntry(
    val now: Long,
    val text: String,
)

@Serializable
private data class FuzzHandshakeFixture(
    val qrText: String,
    val prologueHex: String,
    val responderStaticPrivateHex: String,
    val responderStaticPublicHex: String,
    val initiatorEphemeralPrivateHex: String,
    val responderEphemeralPrivateHex: String,
    val message1Hex: String,
    val message1FramedHex: String,
    val message2Hex: String,
    val message2FramedHex: String,
    val firstInitiatorToResponder: FuzzTransportVector,
    val firstResponderToInitiator: FuzzTransportVector,
)

@Serializable
private data class FuzzTransportVector(
    val framedHex: String,
)
