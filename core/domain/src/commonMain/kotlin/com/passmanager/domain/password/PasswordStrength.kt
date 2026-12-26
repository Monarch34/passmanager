package com.passmanager.domain.password

import kotlin.math.log2
import kotlin.math.min

/**
 * An upper bound on the guessing a password would take. Repeated characters and sequences count
 * little; whether it has leaked is not known here, and wherever this is shown it must say so.
 */
public class PasswordStrength private constructor(
    /** Zero for an empty password. */
    public val bits: Double,
    public val band: Band,
) {

    public enum class Band { Trivial, Weak, Reasonable, Strong }

    public companion object {

        /** How many characters each class adds to the alphabet. */
        private const val Lowercase = 26
        private const val Uppercase = 26
        private const val Digits = 10

        private const val Symbols = 33

        private const val RunLength = 3

        /** What the length of a run is worth, however long it is. */
        private const val RunLengthBits = 4.0

        public fun of(password: String): PasswordStrength {
            if (password.isEmpty()) return PasswordStrength(0.0, Band.Trivial)

            val perCharacter = log2(alphabet(password).toDouble())
            var bits = 0.0
            var at = 0
            while (at < password.length) {
                val run = runLengthAt(password, at)
                if (run >= RunLength) {
                    bits += perCharacter + RunLengthBits
                    at += run
                } else {
                    bits += perCharacter
                    at += 1
                }
            }
            return PasswordStrength(bits, band(bits))
        }

        /**
         * Whole classes for ASCII. Other characters count only as themselves: assuming all of Turkish or
         * Greek would overrate the password.
         */
        private fun alphabet(password: String): Int {
            var width = 0
            if (password.any { it in 'a'..'z' }) width += Lowercase
            if (password.any { it in 'A'..'Z' }) width += Uppercase
            if (password.any { it in '0'..'9' }) width += Digits
            if (password.any { it.isAsciiSymbol() }) width += Symbols
            width += password.filter { !it.isAscii() }.toSet().size
            // With one repeated non-ASCII character the width is 1, and log2(1) would make every bit zero.
            return maxOf(width, 2)
        }

        /** The same character, or consecutive ones in either direction. */
        private fun runLengthAt(password: String, at: Int): Int {
            if (at + 1 >= password.length) return 1
            val step = password[at + 1].code - password[at].code
            if (step !in -1..1) return 1
            var length = 2
            while (
                at + length < password.length &&
                password[at + length].code - password[at + length - 1].code == step
            ) {
                length++
            }
            return length
        }

        private fun band(bits: Double): Band = when {
            bits < 28 -> Band.Trivial
            bits < 48 -> Band.Weak
            bits < 72 -> Band.Reasonable
            else -> Band.Strong
        }

        private fun Char.isAscii() = code in 32..126

        private fun Char.isAsciiSymbol() =
            isAscii() && this !in 'a'..'z' && this !in 'A'..'Z' && this !in '0'..'9'
    }

    public val summary: String
        get() = when (band) {
            Band.Trivial -> "Very weak, guessed in seconds"
            Band.Weak -> "Weak, a single computer could crack it"
            Band.Reasonable -> "Fair, hard to guess unless it has leaked"
            Band.Strong -> "Strong"
        }

    /** For a meter, from 0 to 1. */
    public val fraction: Double get() = min(bits / 96.0, 1.0)
}
