package com.passmanager.domain.item

/** Every function but [closedView] takes digits the caller has revealed for as long as it draws them. */
public object CardNumber {

    /** Typing stops here. */
    public const val MAX_DIGITS: Int = 19

    /** The shortest a card number is (ISO/IEC 7812). */
    public const val MIN_DIGITS: Int = 12

    /** From the first digit only: a full issuer table would go out of date. */
    public fun brand(digits: String): String = when (digits.firstOrNull()) {
        '4' -> "VISA"
        '5', '2' -> "MASTERCARD"
        '3' -> AMEX
        '6' -> "DISCOVER"
        '9' -> "TROY"
        else -> "CARD"
    }

    /** For a card plate too narrow for MASTERCARD. */
    public fun shortBrand(digits: String): String = when (val full = brand(digits)) {
        "MASTERCARD" -> "MC"
        "DISCOVER" -> "DISC"
        else -> full
    }

    /**
     * The [brand] whose logo the card may carry, or null when the digits do not settle it. A 6 starts
     * Discover, Maestro and Troy. A 3 starts Amex (15 digits), Diners Club (14) and JCB (16); it counts
     * as Amex while it is being typed.
     */
    public fun network(digits: String): String? = brand(digits).takeUnless {
        it == "CARD" || it == "DISCOVER" || it == AMEX && (digits.length == DINERS_DIGITS || digits.length > AMEX_DIGITS)
    }

    /** Only an Amex prints it on the front. */
    public fun codeOnFront(digits: String): Boolean = network(digits) == AMEX

    public fun digitsOf(value: String): String =
        value.substring(numberIn(value.length) { value[it] }).filter { it.isDigit() }.take(MAX_DIGITS)

    /**
     * Where the card's number is in the [length] characters [at] gives, so that a note's figures or an
     * IBAN beside it are not taken for it: the first run of digits that starts with as many as a card
     * has and a right check digit. Everything when no run does, or when one may be a longer number, so
     * that a card is never read with fewer digits than it has.
     */
    private inline fun numberIn(length: Int, at: (Int) -> Char): IntRange {
        var i = 0
        while (i < length) {
            val start = i
            val size = if (at(start) == '3') AMEX_DIGITS else USUAL_DIGITS
            var digits = 0
            var end = start
            var longest = start
            while (i < length && (at(i).isDigit() || digits > 0 && at(i).separatesGroups())) {
                if (!at(i++).isDigit()) continue
                digits++
                if (digits == size) end = i
                if (digits == MAX_DIGITS) longest = i
            }
            if (i == start) i++
            if (digits < size) continue
            val goesOn = digits > MAX_DIGITS
            if (digits > size && (!goesOn || !at(longest).isDigit() && endsInCheckDigit(start until longest, at))) break
            if (!(goesOn && at(end).isDigit()) && endsInCheckDigit(start until end, at)) return start until end
        }
        return 0 until length
    }

    /** ISO/IEC 7812 (Luhn). */
    private inline fun endsInCheckDigit(written: IntRange, at: (Int) -> Char): Boolean {
        var sum = 0
        var place = 0
        for (i in written.reversed()) {
            val c = at(i)
            if (!c.isDigit()) continue
            val n = c.digitToInt() * (1 + place++ % 2)
            sum += n / 10 + n % 10
        }
        return sum % 10 == 0
    }

    /** Dashes of any length, and the invisible marks that come with a pasted number, too. */
    private fun Char.separatesGroups(): Boolean = isWhitespace() || this == '.' || this == '/' ||
        category == CharCategory.DASH_PUNCTUATION || category == CharCategory.CONNECTOR_PUNCTUATION || category == CharCategory.FORMAT

    /** Returned as it is when it holds anything but digits and separators, which would be lost. */
    public fun withoutSeparators(stored: String): String {
        val joined = stored.filterNot { it.isWhitespace() || it == '-' }
        return if (joined.all { it.isDigit() }) joined else stored
    }

    /**
     * The number as a closed card shows it, without making it text (ADR-0013): the first digit, a dot
     * for each digit up to the last four, and those. The functions here read it as they read digits.
     */
    public fun closedView(number: SecretText): String = number.withChars { chars, length ->
        val written = numberIn(length) { chars[it] }
        var count = 0
        for (i in written) if (chars[i].isDigit() && count < MAX_DIGITS) count++
        val view = CharArray(count)
        var seen = 0
        for (i in written) {
            if (!chars[i].isDigit() || seen == count) continue
            view[seen] = if (seen == 0 || seen >= count - 4) chars[i] else MASK
            seen++
        }
        view.concatToString()
    }

    /** 4-4-4-4, or 4-6-5 for an Amex, also while typing. Text with more than digits is one group. */
    public fun groups(digits: String): List<String> {
        if (digits.any { !it.isDigit() && it != MASK }) return listOf(digits)
        val sizes = if (digits.length == 15 || digits.firstOrNull() == '3') listOf(4, 6, 5) else listOf(4, 4, 4, 4)
        val out = mutableListOf<String>()
        var at = 0
        for (size in sizes) {
            if (at >= digits.length) break
            out += digits.substring(at, minOf(at + size, digits.length))
            at += size
        }
        if (at < digits.length) out += digits.substring(at)
        return out
    }

    public fun spaced(digits: String): String = groups(digits).joinToString(" ")

    /** Dots for all but the last four. The length is kept: unlike a password's, it is no secret. */
    public fun masked(digits: String): List<String> =
        groups(digits.mapIndexed { i, c -> if (i < digits.length - 4) MASK else c }.joinToString(""))

    /** For a warning, never to refuse: a few cards are issued without a check digit. */
    public fun isMistyped(digits: String): Boolean {
        if (digits.length < (if (digits.startsWith('3')) 15 else 16) || digits.any { !it.isDigit() }) return false
        return !endsInCheckDigit(digits.indices) { digits[it] }
    }

    public fun expiry(stored: String): String {
        val d = expiryDigits(stored)
        return if (d.length <= 2) d else d.substring(0, 2) + "/" + d.substring(2)
    }

    /**
     * Two digits of month and two of year. A single first digit from 2 to 9 is a whole month: 4 is 04.
     *
     * A year starting with 20 may be one written in full, so its third digit is kept until the fourth
     * comes: "12/2028" cut at four digits would be 2020.
     */
    public fun expiryDigits(typed: String): String {
        val monthOfOne = if (typed.length == 1) typed[0] in '2'..'9' else typed.length > 1 && typed[0].isDigit() && !typed[1].isDigit()
        val d = (if (monthOfOne) "0$typed" else typed).filter { it.isDigit() }
        return when {
            !d.startsWith("20", startIndex = 2) -> d.take(4)
            d.length < 6 -> d
            else -> d.take(2) + d.substring(4, 6)
        }
    }

    /** Four digits, the first two 01 to 12. */
    public fun isExpiry(value: CharSequence): Boolean {
        val d = value.filter { it.isDigit() }
        return d.length == 4 && d.substring(0, 2).toInt() in 1..12
    }

    private const val MASK = '•'
    private const val AMEX = "AMEX"
    private const val AMEX_DIGITS = 15
    private const val USUAL_DIGITS = 16
    private const val DINERS_DIGITS = 14
}
