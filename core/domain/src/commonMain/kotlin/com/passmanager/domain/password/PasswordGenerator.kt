package com.passmanager.domain.password

import com.passmanager.crypto.Secret
import com.passmanager.crypto.random.secureRandomBytes
import com.passmanager.domain.item.SecretText

public class PasswordRecipe(
    public val length: Int = DefaultLength,
    public val lowercase: Boolean = true,
    public val uppercase: Boolean = true,
    public val digits: Boolean = true,
    public val symbols: Boolean = true,
    /** Leaves out characters that are misread when copied by hand. */
    public val avoidAmbiguous: Boolean = false,
    /** At least one of every kind turned on. For websites that ask for it; it adds no strength. */
    public val requireEachClass: Boolean = true,
) {

    init {
        require(length in MinLength..MaxLength) {
            "a generated password is $MinLength to $MaxLength characters, not $length"
        }
        require(classes.isNotEmpty()) { "a password needs at least one kind of character" }
        require(!requireEachClass || length >= classes.size) {
            "a $length character password cannot hold one of each of ${classes.size} kinds"
        }
    }

    internal val classes: List<String>
        get() = buildList {
            if (lowercase) add(filtered(LowercaseSet))
            if (uppercase) add(filtered(UppercaseSet))
            if (digits) add(filtered(DigitSet))
            if (symbols) add(filtered(SymbolSet))
        }.filter { it.isNotEmpty() }

    internal val alphabet: String get() = classes.joinToString("")

    private fun filtered(set: String) =
        if (avoidAmbiguous) set.filter { it !in Ambiguous } else set

    public companion object {
        /** Strong even in lower case alone (94 bits), and short enough to retype. */
        public const val DefaultLength: Int = 20

        public const val MinLength: Int = 8
        public const val MaxLength: Int = 128

        private const val LowercaseSet = "abcdefghijklmnopqrstuvwxyz"
        private const val UppercaseSet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        private const val DigitSet = "0123456789"

        private const val SymbolSet = "!#$%&()*+,-./:;<=>?@[]^_{|}~"

        private const val Ambiguous = "Il1|O0[]{}"
    }
}

/** The password is built as bytes and never becomes a `String`, which could not be erased. */
public object PasswordGenerator {

    public fun generate(recipe: PasswordRecipe = PasswordRecipe()): SecretText {
        val alphabet = recipe.alphabet.encodeToByteArray()
        val classes = recipe.classes.map { it.encodeToByteArray() }
        val draws = Draws()

        repeat(MaxAttempts) {
            val password = ByteArray(recipe.length) { alphabet[draws.below(alphabet.size)] }
            // Redrawn, not repaired: placing the missing character would make some passwords likelier.
            if (!recipe.requireEachClass || classes.all { set -> password.any { it in set } }) {
                return SecretText.adopt(Secret.adopt(password))
            }
            password.fill(0)
        }
        // Not reached in practice, and stopping beats returning a weaker password.
        error("could not draw a password matching this recipe")
    }

    /** An upper bound: [PasswordRecipe.requireEachClass] leaves slightly fewer passwords. */
    public fun bits(recipe: PasswordRecipe): Double =
        recipe.length * kotlin.math.log2(recipe.alphabet.length.toDouble())

    private const val MaxAttempts = 10_000

    /** Asks the platform generator for a block at a time, not once per character. */
    private class Draws {
        private var buffer = secureRandomBytes(BlockSize)
        private var at = 0

        fun below(bound: Int): Int {
            // The largest multiple of the bound within a byte. Values from it up are dropped, or the
            // first characters of the alphabet would come up more often.
            val limit = 256 - (256 % bound)
            while (true) {
                val value = next()
                if (value < limit) return value % bound
            }
        }

        private fun next(): Int {
            if (at == buffer.size) {
                buffer.fill(0)
                buffer = secureRandomBytes(BlockSize)
                at = 0
            }
            return buffer[at++].toInt() and 0xff
        }

        private companion object {
            const val BlockSize = 64
        }
    }
}
