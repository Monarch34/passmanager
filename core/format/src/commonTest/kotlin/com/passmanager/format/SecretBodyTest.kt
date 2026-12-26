package com.passmanager.format

import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The body read and written from bytes (ADR-0013 §1) against the kotlinx path it replaces,
 * which is still [VaultBodyCodec]'s `String` codec: the same bytes out, the same contents in.
 */
class SecretBodyTest {

    private fun id(n: Int) = ItemId.parse("00000000-0000-4000-8000-" + n.toString().padStart(12, '0'))!!

    private val awkward = listOf(
        "plain",
        "",
        "quote \" and backslash \\ and slash /",
        "controls \b \u000c \n \r \t and \u0001 \u001f \u007f",
        "Türkçe ığüşöç İ",
        "emoji 🔑 and CJK 鍵",
        "looks like a token 0123456789abcdef0123456789abcdef",
    )

    private fun contents(secret: (Int) -> String): Pair<VaultBody, JsonObject> {
        var n = 0
        fun s() = SecretText.of(secret(n++))
        val items = listOf(
            VaultItem(id(1), 1, 2, ItemPayload.Login("Mail \"quoted\"", s(), "user\\name", "https://x", s())),
            VaultItem(id(2), 3, 4, ItemPayload.Card("Visa", s(), "A B", s(), s(), "12/29", 2, listOf("Shop", "Ünlü"))),
            VaultItem(id(3), 5, 6, ItemPayload.Bank("Bank", s(), "Ziraat", s(), s(), listOf(s(), s(), s()), listOf(id(2)))),
            VaultItem(id(4), 7, 8, ItemPayload.Note("Note", s())),
            VaultItem(id(5), 9, 10, ItemPayload.Identity("Me", s(), "A", "B", "a@b", "+1", "street", "co")),
            VaultItem(id(6), 11, 12, ItemPayload.Login("defaults only")),
        )
        val body = VaultBody(
            items = items,
            deletions = listOf(VaultBody.Deletion(id(9), 13)),
            attachments = listOf("ab".repeat(10)),
            generation = 42,
        )
        val preserved = buildJsonObject {
            put("future", "a newer writer's member")
            put("notes", JsonPrimitive("a top-level member is not an item field"))
        }
        return body to preserved
    }

    /** The JSON the plaintext carries: as many bytes as its length says, without the padding after them. */
    private fun written(body: VaultBody, preserved: JsonObject): ByteArray =
        SecretBody.encode(body, preserved).use { secret -> secret.reveal { it.copyOfRange(4, 4 + it.u32(0).toInt()) } }

    @Test
    fun `R-CRYPTO-05 the body is written byte for byte as kotlinx wrote it`() {
        for (value in awkward) {
            val (body, preserved) = contents { value + it }
            val old = VaultBodyCodec.encode(body, preserved).encodeToByteArray()
            assertContentEquals(old, written(body, preserved), "with secrets like \"$value\"")
        }
    }

    @Test
    fun `R-VAULT-18 the plaintext is whole steps of 64 KiB with zeros after the JSON`() {
        fun plain(noteLength: Int): ByteArray {
            val note = ItemPayload.Note("Note", SecretText.of("n".repeat(noteLength)))
            val body = VaultBody(items = listOf(VaultItem(id(1), 1, 1, note)))
            return SecretBody.encode(body, JsonObject(emptyMap())).use { secret -> secret.reveal { it.copyOf() } }
        }
        val step = 64 * 1024
        val short = plain(1)
        val around = 4 + short.u32(0).toInt() - 1

        assertEquals(step, short.size)
        assertTrue(short.drop(around + 1).all { it == 0.toByte() }, "something other than zeros pads the body")
        assertEquals(step, plain(step - around).size, "a body that fills its step exactly")
        assertEquals(2 * step, plain(step - around + 1).size, "a body one byte longer")
    }

    @Test
    fun `R-CRYPTO-05 the body reads to the contents kotlinx read`() {
        for (value in awkward) {
            val (body, preserved) = contents { value + it }
            val bytes = VaultBodyCodec.encode(body, preserved).encodeToByteArray()
            val old = VaultBodyCodec.decode(bytes.decodeToString())
            val new = SecretBody.decode(bytes, 0, bytes.size)
            assertEquals(old.body, new.body, "with secrets like \"$value\"")
            assertEquals(old.preserved, new.preserved)
            assertEquals(body, new.body)
        }
    }

    @Test
    fun `R-CRYPTO-05 an escaped member name is still a secret field`() {
        val text = """{"items":[{"id":"${id(1).value}","createdAt":1,"updatedAt":1,""" +
            """"payload":{"type":"login","title":"t","password":"sécr\"et"}}]}"""
        val bytes = text.encodeToByteArray()
        val new = SecretBody.decode(bytes, 0, bytes.size)
        assertEquals(VaultBodyCodec.decode(text).body, new.body)
        val login = new.body.items.single().payload as ItemPayload.Login
        assertEquals("sécr\"et", login.password.revealed())
    }

    @Test
    fun `R-CRYPTO-05 nesting is held to the same limit`() {
        fun nested(depth: Int): ByteArray =
            ("""{"items":[],"deep":""" + "[".repeat(depth - 1) + "]".repeat(depth - 1) + "}").encodeToByteArray()
        val within = nested(32)
        SecretBody.decode(within, 0, within.size)
        val over = nested(33)
        assertFailsWith<IllegalArgumentException> { SecretBody.decode(over, 0, over.size) }
    }

    @Test
    fun `R-CRYPTO-05 the secret fields are the model's and no plain field shares a name`() {
        assertEquals(
            setOf("notes", "password", "cardNumber", "cardCvc", "accountNumber", "previousPasswords"),
            SecretBody.secretKeys,
        )
        assertEquals(emptySet(), SecretBody.secretKeys intersect SecretBody.plainKeys)
        assertTrue("title" in SecretBody.plainKeys && "payload" in SecretBody.plainKeys)
    }

    /**
     * Damaged bodies, made by mutating real ones with ASCII: the new reader fails exactly when
     * the old one did, and otherwise reads the same contents. ASCII keeps both readers on
     * valid UTF-8; escaped lone surrogates are skipped, because the old path turned them into
     * different bytes on the JVM and on iOS.
     */
    @Test
    fun `R-CRYPTO-05 damaged bodies are read as the old reader read them`() {
        val alphabet = "{}[]\":,\\/ubfnrt0189aAeE-+.lnusx \u0001".toCharArray()
        val seeds = awkward.map { value ->
            val (body, preserved) = contents { value + it }
            VaultBodyCodec.encode(body, preserved)
        }
        val random = Random(20261218)
        var compared = 0
        repeat(4000) { round ->
            val chars = StringBuilder(seeds[round % seeds.size])
            repeat(1 + random.nextInt(4)) {
                val at = random.nextInt(chars.length)
                when (random.nextInt(3)) {
                    0 -> chars[at] = alphabet[random.nextInt(alphabet.size)]
                    1 -> chars.insert(at, alphabet[random.nextInt(alphabet.size)])
                    else -> chars.deleteAt(at)
                }
            }
            val text = chars.toString()
            if (Regex("\\\\u[dD][89abAB]").containsMatchIn(text)) return@repeat
            val old = read { VaultBodyCodec.decode(text) }
            val bytes = text.encodeToByteArray()
            val new = read { SecretBody.decode(bytes, 0, bytes.size) }
            when {
                old == null && new == null -> Unit
                old == null || new == null ->
                    fail("round $round: old ${if (old == null) "failed" else "read"}, new ${if (new == null) "failed" else "read"}:\n$text")
                else -> {
                    assertEquals(old.body, new.body, "round $round:\n$text")
                    assertEquals(old.preserved, new.preserved, "round $round")
                    compared++
                }
            }
        }
        assertTrue(compared > 100, "only $compared mutated bodies were readable")
    }

    private fun read(block: () -> VaultBodyCodec.Decoded): VaultBodyCodec.Decoded? = try {
        block()
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        // What `PmVault.parsePlaintext` catches; anything else would end the app on iOS.
        null
    }
}
