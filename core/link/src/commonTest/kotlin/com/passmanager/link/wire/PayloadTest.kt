package com.passmanager.link.wire

import com.passmanager.crypto.Secret
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PayloadTest {

    private fun decodeMessage(message: LinkMsg): LinkMsg {
        val decoded = assertIs<Decoded.Ok>(PayloadCodec.decode(Secret.of(PayloadCodec.encode(message))))
        return assertIs<Payload.Message>(decoded.payload).message
    }

    @Test
    fun `every message round-trips`() {
        val messages = listOf(
            LinkMsg.Hello(),
            LinkMsg.Hello(resume = "abc", caps = listOf("x")),
            LinkMsg.HelloAck(verify = true),
            LinkMsg.Verify("123456"),
            LinkMsg.VerifyResult(ok = false, attemptsLeft = 2),
            LinkMsg.Confirmed,
            LinkMsg.SessionReady("tok", 600),
            LinkMsg.ListItems,
            LinkMsg.ItemPage(0, true, listOf(Item("id-1", "GitHub", "ayse", "https://github.com", "login"))),
            LinkMsg.GetPassword(7, "id-1"),
            LinkMsg.Denied(7, DeniedCode.Timeout),
            LinkMsg.Ping,
            LinkMsg.Pong,
            LinkMsg.Locked,
            LinkMsg.Bye("idle"),
            LinkMsg.Error(ErrorCode.Unsupported),
        )
        for (message in messages) assertEquals(message, decodeMessage(message), message.toString())
    }

    @Test
    fun `the wire form is JSON with a type discriminator`() {
        val bytes = PayloadCodec.encode(LinkMsg.GetPassword(1, "x"))
        assertEquals(1, bytes[0].toInt())
        assertEquals("""{"type":"get","req":1,"id":"x"}""", bytes.copyOfRange(1, bytes.size).decodeToString())
    }

    @Test
    fun `unknown fields are ignored and an unknown type is unsupported`() {
        val withExtra = byteArrayOf(1) + """{"type":"ping","future":[1,2,3]}""".encodeToByteArray()
        assertIs<Payload.Message>(assertIs<Decoded.Ok>(PayloadCodec.decode(Secret.of(withExtra))).payload)
        val unknownType = byteArrayOf(1) + """{"type":"teleport","to":"mars"}""".encodeToByteArray()
        assertIs<Decoded.Unsupported>(PayloadCodec.decode(Secret.of(unknownType)))
    }

    @Test
    fun `malformed payloads are refused before a parser sees them`() {
        assertIs<Decoded.Malformed>(PayloadCodec.decode(Secret.of(ByteArray(0))), "empty")
        assertIs<Decoded.Malformed>(PayloadCodec.decode(Secret.of(byteArrayOf(9, 1, 2))), "unknown kind")
        assertIs<Decoded.Malformed>(PayloadCodec.decode(Secret.of(byteArrayOf(1))), "no body")
        val bomb = byteArrayOf(1) + ByteArray(40_000) { '['.code.toByte() }
        assertIs<Decoded.Malformed>(PayloadCodec.decode(Secret.of(bomb)), "depth")
        val badUtf8 = byteArrayOf(1, '{'.code.toByte(), 0xff.toByte(), '}'.code.toByte())
        assertIs<Decoded.Malformed>(PayloadCodec.decode(Secret.of(badUtf8)), "utf-8")
        val notJson = byteArrayOf(1) + "type=ping".encodeToByteArray()
        assertIs<Decoded.Malformed>(PayloadCodec.decode(Secret.of(notJson)), "not json")
        val tooBig = byteArrayOf(1) + ByteArray(PayloadCodec.MaxJsonBytes + 1) { ' '.code.toByte() }
        assertIs<Decoded.Malformed>(PayloadCodec.decode(Secret.of(tooBig)), "too big")
    }

    @Test
    fun `a secret frame carries the request number and the bytes and nothing is a String`() {
        val password = Secret.of("p@ss wörd".encodeToByteArray())
        val plaintext = PayloadCodec.encodeSecret(0x01020304, password)
        assertEquals(2, plaintext[0].toInt())
        val decoded = assertIs<Payload.SecretFrame>(assertIs<Decoded.Ok>(PayloadCodec.decode(Secret.of(plaintext))).payload)
        assertEquals(0x01020304, decoded.req)
        assertEquals("p@ss wörd", decoded.password.toByteArray().decodeToString())
        assertIs<Decoded.Malformed>(PayloadCodec.decode(Secret.of(byteArrayOf(2, 0, 0, 0, 1))), "empty password")
    }

    /**
     * The secret frame is not padded, so anyone on the wire reads the password's length off the
     * sealed frame: five bytes here plus the 16-byte tag. This pins today's wire format, not a
     * decision that the leak is fine; padding the frame is a wire-format change, and this test
     * changes with it.
     */
    @Test
    fun `R-LINK-03 a secret frame is the password plus five bytes so its sealed length shows the password's length`() {
        for (length in listOf(1, 14, PayloadCodec.MaxPasswordBytes)) {
            val plaintext = PayloadCodec.encodeSecret(7, Secret.of(ByteArray(length) { 'a'.code.toByte() }))
            assertEquals(5 + length, plaintext.size)
        }
    }

    @Test
    fun `items are bounded`() {
        assertTrue(Item("id", "t").isWellFormed())
        assertTrue(!Item("", "t").isWellFormed())
        assertTrue(!Item("id", "t", category = "wallet").isWellFormed())
        assertTrue(!Item("id", "x".repeat(Item.MaxTitleLength + 1)).isWellFormed())
    }

    @Test
    fun `depth guard ignores brackets inside strings`() {
        assertTrue(JsonGuard.depthWithin("""{"a":"[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[["}""".encodeToByteArray(), 2))
        assertTrue(!JsonGuard.depthWithin("[[[".encodeToByteArray(), 2))
        assertTrue(JsonGuard.depthWithin("""{"a":"\"[","b":[1]}""".encodeToByteArray(), 2))
    }

    @Test
    fun `R-LINK-08 a listing is paged so no page's body exceeds the byte cap`() {
        val maxBytes = 4_096
        // Sizes from a few bytes to one entry larger than the cap, and quotes that JSON escapes.
        val items = List(300) { n ->
            Item("id-$n", "Entry \"$n\"", "u".repeat(n % 7 * 10), "https://e.com/" + "p".repeat(n * 37 % 1_900), "login")
        } + Item("id-big", "Big", "", "\u0001".repeat(Item.MaxUrlLength), "login")
        val pages = PayloadCodec.pages(items, maxItems = 100, maxBytes = maxBytes)

        assertEquals(items, pages.flatten())
        pages.forEachIndexed { seq, page ->
            assertTrue(page.size in 1..100)
            val body = PayloadCodec.encode(LinkMsg.ItemPage(seq, seq == pages.lastIndex, page)).size - 1
            assertTrue(body <= maxBytes || page.size == 1, "page $seq is $body bytes with ${page.size} entries")
        }
        assertEquals(listOf(Item("id-big", "Big", "", "\u0001".repeat(Item.MaxUrlLength), "login")), pages.last())
        assertEquals(listOf(emptyList()), PayloadCodec.pages(emptyList(), maxItems = 100, maxBytes = maxBytes))
        assertEquals(3, PayloadCodec.pages(List(250) { Item("id-$it", "x") }, maxItems = 100, maxBytes = maxBytes).size)
    }
}
