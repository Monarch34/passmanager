package com.passmanager.domain.password

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PasswordGeneratorTest {

    private fun generate(recipe: PasswordRecipe) =
        PasswordGenerator.generate(recipe).reveal { it }

    @Test
    fun `a password is the length that was asked for`() {
        for (length in listOf(8, 20, 64, 128)) {
            assertEquals(length, generate(PasswordRecipe(length = length)).length)
        }
    }

    @Test
    fun `only the selected kinds appear`() {
        val digitsOnly = generate(
            PasswordRecipe(length = 64, lowercase = false, uppercase = false, symbols = false)
        )
        assertTrue(digitsOnly.all { it in '0'..'9' }, digitsOnly)

        val letters = generate(PasswordRecipe(length = 64, digits = false, symbols = false))
        assertTrue(letters.all { it in 'a'..'z' || it in 'A'..'Z' }, letters)
    }

    @Test
    fun `every selected kind is present when it is required`() {
        // Short, where the rule is hard to satisfy.
        repeat(200) {
            val password = generate(PasswordRecipe(length = 8))
            assertTrue(password.any { it in 'a'..'z' }, password)
            assertTrue(password.any { it in 'A'..'Z' }, password)
            assertTrue(password.any { it in '0'..'9' }, password)
            assertTrue(password.any { !it.isLetterOrDigit() }, password)
        }
    }

    @Test
    fun `without the requirement a class may be missing`() {
        val missing = (1..400).map {
            generate(PasswordRecipe(length = 8, requireEachClass = false))
        }.count { password -> password.none { it in '0'..'9' } }
        assertTrue(missing > 0, "no draw of 400 was missing a digit; the rule is not optional")
    }

    @Test
    fun `ambiguous characters can be excluded`() {
        val password = generate(PasswordRecipe(length = 128, avoidAmbiguous = true))
        for (character in "Il1|O0[]{}") {
            assertTrue(character !in password, "$character survived: $password")
        }
    }

    @Test
    fun `two draws are not the same password`() {
        val drawn = (1..100).map { generate(PasswordRecipe()) }.toSet()
        assertEquals(100, drawn.size)
    }

    @Test
    fun `the whole alphabet is reachable`() {
        // Guards against an off-by-one in the bound or the rejection limit.
        val seen = (1..400).flatMap { generate(PasswordRecipe(length = 64)).toList() }.toSet()
        val alphabet = PasswordRecipe(length = 64).let { recipe ->
            recipe.alphabetForTest().toSet()
        }
        assertEquals(emptySet(), alphabet - seen, "some characters were never drawn")
    }

    @Test
    fun `a recipe that cannot be satisfied is refused`() {
        assertFailsWith<IllegalArgumentException> { PasswordRecipe(length = 3) }
        assertFailsWith<IllegalArgumentException> {
            PasswordRecipe(lowercase = false, uppercase = false, digits = false, symbols = false)
        }
        assertFailsWith<IllegalArgumentException> { PasswordRecipe(length = 500) }
    }

    @Test
    fun `the advertised bits match the alphabet`() {
        // 20 * log2(26) = 94.0
        val lower = PasswordRecipe(
            length = 20, uppercase = false, digits = false, symbols = false,
        )
        assertTrue(PasswordGenerator.bits(lower) in 93.9..94.1, "${PasswordGenerator.bits(lower)}")
    }
}

class PasswordStrengthTest {

    private fun bits(password: String) = PasswordStrength.of(password).bits

    @Test
    fun `an empty password is zero rather than undefined`() {
        assertEquals(0.0, bits(""))
        assertEquals(PasswordStrength.Band.Trivial, PasswordStrength.of("").band)
    }

    @Test
    fun `a repeated character does not get stronger by being longer`() {
        assertTrue(bits("aaaaaaaaaaaaaaaaaaaa") < 12, "${bits("aaaaaaaaaaaaaaaaaaaa")}")
        assertEquals(PasswordStrength.Band.Trivial, PasswordStrength.of("aaaaaaaaaaaaaaaaaaaa").band)
    }

    @Test
    fun `a counted sequence is not strong`() {
        for (sequence in listOf("123456789012", "abcdefghijkl", "zyxwvutsrqpo")) {
            val naive = sequence.length * kotlin.math.log2(if (sequence[0].isDigit()) 10.0 else 26.0)
            assertTrue(bits(sequence) < naive / 2, "$sequence scored ${bits(sequence)} of $naive")
            assertEquals(PasswordStrength.Band.Trivial, PasswordStrength.of(sequence).band, sequence)
        }
        // Two runs, not one: 9 to 0 is not a step of one.
        assertTrue(bits("123456789012") > bits("123456789"))
    }

    @Test
    fun `a run inside a password only discounts the run`() {
        val withRun = bits("Kq7aaaaaaaa#Zt")
        val without = bits("Kq7#Zt")
        assertTrue(withRun - without < 12, "$withRun vs $without")
        assertTrue(withRun > without, "a run must still cost something")
    }

    @Test
    fun `a drawn password lands in the strong band`() {
        val drawn = PasswordGenerator.generate(PasswordRecipe(length = 20)).reveal { it }
        val strength = PasswordStrength.of(drawn)
        assertEquals(PasswordStrength.Band.Strong, strength.band, "$drawn scored ${strength.bits}")
    }

    @Test
    fun `a longer password of the same alphabet scores higher`() {
        assertTrue(bits("k7#Ztq") < bits("k7#Ztqm2!Xr"))
    }

    @Test
    fun `a wider alphabet scores higher at the same length`() {
        assertTrue(bits("kqmzrtvw") < bits("kQ7#zRtv"))
    }

    @Test
    fun `a Turkish password is not credited with an alphabet nobody searched`() {
        val turkish = PasswordStrength.of("şifreğüı")
        assertTrue(turkish.bits < PasswordStrength.of("kQ7#zRtv").bits, "${turkish.bits}")
        assertTrue(turkish.bits > 0)
    }

    @Test
    fun `one repeated non-ASCII character does not divide by a one character alphabet`() {
        assertTrue(PasswordStrength.of("şşşşşşşş").bits > 0)
    }

    @Test
    fun `the bands are ordered`() {
        val ascending = listOf("aaaa", "hunter2", "Tr0ub4dor", "kQ7#zRtvm2!XrpL9&Wd")
        val bands = ascending.map { PasswordStrength.of(it).band.ordinal }
        assertEquals(bands.sorted(), bands, "$bands")
    }

    @Test
    fun `the meter saturates rather than exceeding one`() {
        val long = PasswordGenerator.generate(PasswordRecipe(length = 128)).reveal { it }
        assertTrue(PasswordStrength.of(long).fraction <= 1.0)
    }
}

/** A copy of the generator's alphabet, which is internal. */
private fun PasswordRecipe.alphabetForTest(): String =
    (if (lowercase) "abcdefghijklmnopqrstuvwxyz" else "") +
        (if (uppercase) "ABCDEFGHIJKLMNOPQRSTUVWXYZ" else "") +
        (if (digits) "0123456789" else "") +
        (if (symbols) "!#$%&()*+,-./:;<=>?@[]^_{|}~" else "")
