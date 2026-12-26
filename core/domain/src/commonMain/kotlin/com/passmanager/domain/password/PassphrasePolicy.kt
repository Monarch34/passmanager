package com.passmanager.domain.password

import com.passmanager.crypto.Secret

/**
 * The shortest passphrase this application lets anyone choose (ADR-0012).
 *
 * A copied vault is guessed offline, one Argon2id derivation a try, and the passphrase is the
 * whole defence. The floor applies where a passphrase is chosen — creating a vault, changing
 * its passphrase, writing an export — and never where one is entered, so a vault made under an
 * earlier, shorter floor still opens.
 *
 * A character is a Unicode code point, counted the same way on every platform and in the core:
 * an emoji is one, and "ğ" is one typed as one letter and two typed as `g` and a combining
 * breve. Nothing is normalised, because normalising would change the key of an existing vault.
 */
public object PassphrasePolicy {

    /** NIST SP 800-63B rev. 4: fifteen for a password that is the only factor. */
    public const val MinLength: Int = 15

    /** Unicode code points in [text]; a surrogate pair is one. */
    public fun codePoints(text: String): Int {
        var pairs = 0
        for (i in 1 until text.length) {
            if (text[i].isLowSurrogate() && text[i - 1].isHighSurrogate()) pairs++
        }
        return text.length - pairs
    }

    /**
     * Unicode code points in UTF-8 [bytes], without decoding them into a string: every byte that
     * is not a continuation byte (`10xxxxxx`) starts one.
     */
    public fun codePointsInUtf8(bytes: ByteArray): Int = bytes.count { (it.toInt() and 0xC0) != 0x80 }

    /** Whether [text] may be chosen as a passphrase. For a screen's button; the core checks again. */
    public fun accepts(text: String): Boolean = codePoints(text) >= MinLength

    /**
     * The rule as it is said under a passphrase being chosen. It counts down as [typed] grows: a
     * field that turned red on the first letter would call wrong what is only unfinished.
     */
    public fun rule(typed: String): String {
        val left = MinLength - codePoints(typed)
        return "At least $MinLength characters" + if (typed.isEmpty() || left <= 0) "." else ", $left to go."
    }

    /** Throws [PassphraseTooShort] when [passphrase] has fewer than [MinLength] code points. */
    public fun require(passphrase: Secret) {
        val length = passphrase.reveal { codePointsInUtf8(it) }
        if (length < MinLength) throw PassphraseTooShort(length)
    }
}

/**
 * A passphrase being chosen is shorter than [PassphrasePolicy.MinLength]. A screen checks first,
 * so reaching this is a screen's bug; the message is still a sentence the owner can read.
 */
public class PassphraseTooShort(public val length: Int) :
    IllegalArgumentException("A new passphrase needs at least ${PassphrasePolicy.MinLength} characters.")
