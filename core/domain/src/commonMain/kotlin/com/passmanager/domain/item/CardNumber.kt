package com.passmanager.domain.item

/**
 * What a card's digits say about how the card should be read.
 *
 * Here rather than in a screen because all three applications draw a card and all three would
 * otherwise each decide for themselves where the spaces go — and because none of this is a
 * display detail: a number grouped the way it is printed is a number the owner can check
 * against the plastic in their hand, and one grouped 4-4-4-4 when it is an Amex is a number
 * they will read out wrongly.
 *
 * Only [closedView] takes a [SecretText]: it is what a card shows while its number is not
 * revealed, and is drawn wherever a card is, so it must not make the number text. Everything
 * else takes digits a caller revealed for exactly as long as it takes to draw them, which keeps
 * the decision about how long a secret is in memory at the call site where it can be seen.
 */
public object CardNumber {

    /** The longest a card number gets, and the point at which typing stops. */
    public const val MAX_DIGITS: Int = 19

    /** The shortest a card number is (ISO/IEC 7812); fewer digits are a number not finished. */
    public const val MIN_DIGITS: Int = 12

    /**
     * The name printed on the card, worked out from the first digit.
     *
     * Deliberately shallow. A full issuer-identification lookup is a table that ages, needs
     * updating and tells a network nothing it needed to know; the first digit gets the four
     * cases that matter right and says "CARD" for everything else rather than guessing.
     */
    public fun brand(digits: String): String = when (digits.firstOrNull()) {
        '4' -> "VISA"
        '5', '2' -> "MASTERCARD"
        '3' -> AMEX
        '6' -> "DISCOVER"
        '9' -> "TROY"
        else -> "CARD"
    }

    /** The same name where a card plate is too narrow to hold MASTERCARD. */
    public fun shortBrand(digits: String): String = when (val full = brand(digits)) {
        "MASTERCARD" -> "MC"
        "DISCOVER" -> "DISC"
        else -> full
    }

    /**
     * The [brand] whose own mark the card may carry, or null when the digits do not settle it: a
     * wrong word is a slip, a wrong logo is a wrong card. A 6 starts Discover, Maestro and Troy
     * alike. Of the numbers that start with 3 a Diners Club has fourteen digits and a JCB sixteen;
     * only an Amex has fifteen, and it keeps its mark while it is being typed.
     */
    public fun network(digits: String): String? = brand(digits).takeUnless {
        it == "CARD" || it == "DISCOVER" || it == AMEX && (digits.length == DINERS_DIGITS || digits.length > AMEX_DIGITS)
    }

    /** Whether the security code is printed on the front, beside the number, as only an Amex's is. */
    public fun codeOnFront(digits: String): Boolean = network(digits) == AMEX

    /** The number's digits only. Everything here works on these, never on what was typed. */
    public fun digitsOf(value: String): String =
        value.substring(numberIn(value.length) { value[it] }).filter { it.isDigit() }.take(MAX_DIGITS)

    /**
     * Where the card's number is in the [length] characters [at] gives, so that neither a note's
     * figures nor an IBAN beside it are taken for it: the first run of digits that begins with as
     * many as a card has, the last of them their check digit. All of them when no run does, and
     * when one may be a longer number than most: a card is never read with fewer digits than it has.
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

    /** Whether the last of the digits [written] holds follows from the others (ISO/IEC 7812, Luhn). */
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

    /** Spaces, dashes of any length, dots, and the marks nobody sees that come with a pasted number. */
    private fun Char.separatesGroups(): Boolean = isWhitespace() || this == '.' || this == '/' ||
        category == CharCategory.DASH_PUNCTUATION || category == CharCategory.CONNECTOR_PUNCTUATION || category == CharCategory.FORMAT

    /**
     * A [stored] number without the spaces and dashes it was written with. One that holds anything
     * else is given back as it is: it may come from a form that took any text, and its digits alone
     * would lose the rest.
     */
    public fun withoutSeparators(stored: String): String {
        val joined = stored.filterNot { it.isWhitespace() || it == '-' }
        return if (joined.all { it.isDigit() }) joined else stored
    }

    /**
     * The number as a card shows it closed, worked out from the field's bytes without making
     * the number text (ADR-0013): its first digit, a dot for each digit up to the last four,
     * and the last four. [brand], [shortBrand], [groups] and [masked] read it as they read the
     * digits, and the last four are what [masked] shows; the first digit is the brand printed
     * on the card's face.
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

    /**
     * The groups a card is printed in: four fours, or 4-6-5 on the fifteen-digit Amex.
     *
     * Grouping is decided by the length of what has been typed so far, so a number being
     * entered regroups itself the moment it becomes an Amex rather than after it is saved. What
     * holds more than digits ([withoutSeparators]) is one group, as it was written.
     */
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

    /** The number as it is typed: the groups with a space between them. */
    public fun spaced(digits: String): String = groups(digits).joinToString(" ")

    /**
     * What a card face shows when the number is not revealed: dots for everything but the last
     * four, in the card's own grouping.
     *
     * The last four are shown because they are what a statement shows and what a shop asks for,
     * and they cannot be charged with. The rest keeps the number's own length — unlike a masked
     * password, a card's length is printed on the card and is not worth hiding.
     */
    public fun masked(digits: String): List<String> =
        groups(digits.mapIndexed { i, c -> if (i < digits.length - 4) MASK else c }.joinToString(""))

    /**
     * Whether [digits] are as many as their card has and the last one is not their check digit.
     * Something to say while a number is typed and nothing to refuse one for: a few cards are
     * issued without it.
     */
    public fun isMistyped(digits: String): Boolean {
        if (digits.length < (if (digits.startsWith('3')) 15 else 16) || digits.any { !it.isDigit() }) return false
        return !endsInCheckDigit(digits.indices) { digits[it] }
    }

    /** Month and year as they are printed, from the four digits that are stored. */
    public fun expiry(stored: String): String {
        val d = expiryDigits(stored)
        return if (d.length <= 2) d else d.substring(0, 2) + "/" + d.substring(2)
    }

    /**
     * What an expiry field keeps of [typed]: a month of two digits and a year of two. A first
     * digit no month of two starts with is a whole month: 4 is 04.
     *
     * A year that starts with 20 may be one being written in full, so its third digit is kept
     * until the fourth comes and the last two are the year. "12/2028" cut at four digits would
     * be the year 2020.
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

    /** Whether [value] is a whole month and year — four digits, the first two 01 to 12. */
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
