package com.passmanager.domain.password

import com.passmanager.crypto.Secret
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** R-VAULT-13: what counts as one character, and where the floor is (ADR-0012 §1, §2). */
class PassphrasePolicyTest {

    private val composedG = "ğ"
    private val decomposedG = "ğ"
    private val key = "🔑"
    private val turkish = "ğüşıöçĞÜŞİÖÇğüş"

    @Test
    fun `R-VAULT-13 codePoints returns 1 when ğ is one precomposed letter`() {
        assertEquals(1, PassphrasePolicy.codePoints(composedG))
    }

    @Test
    fun `R-VAULT-13 codePoints returns 2 when ğ is g and a combining breve`() {
        assertEquals(2, PassphrasePolicy.codePoints(decomposedG))
    }

    @Test
    fun `R-VAULT-13 codePoints returns 1 when the text is one emoji`() {
        assertEquals(1, PassphrasePolicy.codePoints(key))
    }

    @Test
    fun `R-VAULT-13 codePointsInUtf8 returns 15 when fifteen Turkish letters take 30 bytes`() {
        val bytes = turkish.encodeToByteArray()
        assertEquals(30, bytes.size, "the sample is two bytes a letter")
        assertEquals(15, PassphrasePolicy.codePointsInUtf8(bytes))
    }

    @Test
    fun `R-VAULT-13 codePointsInUtf8 returns what codePoints returns for every sample`() {
        for (text in listOf("", "a", composedG, decomposedG, key, turkish, "open sesame $key ğ", "中文密码")) {
            assertEquals(PassphrasePolicy.codePoints(text), PassphrasePolicy.codePointsInUtf8(text.encodeToByteArray()), text)
        }
    }

    @Test
    fun `R-VAULT-13 accepts returns false when the text has 14 code points`() {
        assertFalse(PassphrasePolicy.accepts("a".repeat(14)))
    }

    @Test
    fun `R-VAULT-13 accepts returns true when the text has 15 code points`() {
        assertTrue(PassphrasePolicy.accepts("a".repeat(15)))
    }

    @Test
    fun `R-VAULT-13 accepts returns false when 14 code points take 15 UTF-16 units`() {
        assertFalse(PassphrasePolicy.accepts("a".repeat(13) + key))
    }

    @Test
    fun `R-VAULT-13 the rule says how many characters are missing while some are typed`() {
        assertEquals("At least 15 characters.", PassphrasePolicy.rule(""))
        assertEquals("At least 15 characters, 14 to go.", PassphrasePolicy.rule(key))
        assertEquals("At least 15 characters, 1 to go.", PassphrasePolicy.rule("a".repeat(14)))
        assertEquals("At least 15 characters.", PassphrasePolicy.rule("a".repeat(15)))
        assertEquals("At least 15 characters.", PassphrasePolicy.rule("a".repeat(40)))
    }

    @Test
    fun `R-VAULT-13 require throws PassphraseTooShort when the secret has 14 code points`() {
        Secret.ofUtf8(turkish.dropLast(1)).use { short ->
            assertFailsWith<PassphraseTooShort> { PassphrasePolicy.require(short) }
        }
    }

    @Test
    fun `R-VAULT-13 require returns when the secret has 15 code points`() {
        Secret.ofUtf8(turkish).use { PassphrasePolicy.require(it) }
    }
}
