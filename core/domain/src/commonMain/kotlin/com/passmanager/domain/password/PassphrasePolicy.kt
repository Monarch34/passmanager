package com.passmanager.domain.password

import com.passmanager.crypto.Secret

/**
 * The shortest passphrase one may choose (ADR-0012). It is never applied where one is entered, so an
 * older vault with a shorter one still opens.
 *
 * Counted in Unicode code points. Nothing is normalised: that would change an existing vault's key.
 */
public object PassphrasePolicy {

    /** NIST SP 800-63B rev. 4, for a password that is the only factor. */
    public const val MinLength: Int = 15

    /** A surrogate pair is one. */
    public fun codePoints(text: String): Int {
        var pairs = 0
        for (i in 1 until text.length) {
            if (text[i].isLowSurrogate() && text[i - 1].isHighSurrogate()) pairs++
        }
        return text.length - pairs
    }

    /** Without making a string: every byte but a continuation byte (`10xxxxxx`) starts one. */
    public fun codePointsInUtf8(bytes: ByteArray): Int = bytes.count { (it.toInt() and 0xC0) != 0x80 }

    /** For a screen's button; the core checks again. */
    public fun accepts(text: String): Boolean = codePoints(text) >= MinLength

    /** Counts down as [typed] grows, so that an unfinished passphrase is not called wrong. */
    public fun rule(typed: String): String {
        val left = MinLength - codePoints(typed)
        return "At least $MinLength characters" + if (typed.isEmpty() || left <= 0) "." else ", $left to go."
    }

    public fun require(passphrase: Secret) {
        val length = passphrase.reveal { codePointsInUtf8(it) }
        if (length < MinLength) throw PassphraseTooShort(length)
    }
}

/** A screen checks first, so reaching this is its bug. The owner may still read the message. */
public class PassphraseTooShort(public val length: Int) :
    IllegalArgumentException("A new passphrase needs at least ${PassphrasePolicy.MinLength} characters.")
