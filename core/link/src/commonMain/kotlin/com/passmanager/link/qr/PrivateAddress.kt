package com.passmanager.link.qr

/**
 * Whether an address literal names a private, on-premises network.
 *
 * The QR carries IP literals and never names, so nothing here resolves anything: a name
 * would mean DNS, and DNS is how a "LAN" address quietly becomes an attacker's server. What
 * is accepted is what a home or office network hands out — RFC 1918, link-local, ULA — and
 * what is refused is everything that is not a peer on the same wire: loopback, multicast,
 * the unspecified address, and every public range.
 *
 * Written here rather than taken from `java.net`, because `InetAddress` resolves names on
 * the way in, `isSiteLocalAddress` does not know IPv6 ULA, and the phone has to reach the
 * same verdict as the desktop from the same bytes.
 */
public object PrivateAddress {

    public fun isPrivate(literal: String): Boolean {
        val v4 = parseV4(literal)
        if (v4 != null) return isPrivateV4(v4)
        val v6 = parseV6(literal) ?: return false
        return isPrivateV6(v6)
    }

    private fun isPrivateV4(octets: IntArray): Boolean {
        val (a, b) = octets[0] to octets[1]
        return when {
            a == 10 -> true
            a == 172 && b in 16..31 -> true
            a == 192 && b == 168 -> true
            a == 169 && b == 254 -> true
            else -> false
        }
    }

    private fun isPrivateV6(groups: IntArray): Boolean {
        val first = groups[0]
        return when {
            first and 0xfe00 == 0xfc00 -> true   // fc00::/7, unique local
            first and 0xffc0 == 0xfe80 -> true   // fe80::/10, link-local
            else -> false
        }
    }

    /** Four decimal octets, no leading zeros, nothing else. */
    public fun parseV4(text: String): IntArray? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
            if (part.length > 1 && part[0] == '0') return null
            val value = part.toInt()
            if (value > 255) return null
            octets[i] = value
        }
        return octets
    }

    /** Eight 16-bit groups from the usual hex notation with at most one `::`; no zone, no brackets, no embedded IPv4. */
    public fun parseV6(text: String): IntArray? {
        if (text.isEmpty() || text.length > 39 || text.count { it == ':' } > 7 || text.contains('%') || text.contains('[')) return null
        val halves = text.split("::")
        if (halves.size > 2) return null
        val head = if (halves[0].isEmpty()) emptyList() else halves[0].split(':')
        val tail = if (halves.size == 2 && halves[1].isNotEmpty()) halves[1].split(':') else emptyList()
        if (halves.size == 1 && head.size != 8) return null
        if (halves.size == 2 && head.size + tail.size > 7) return null
        val groups = IntArray(8)
        fun group(s: String): Int? {
            if (s.isEmpty() || s.length > 4 || !s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            return s.toInt(16)
        }
        for (i in head.indices) groups[i] = group(head[i]) ?: return null
        for (i in tail.indices) groups[8 - tail.size + i] = group(tail[i]) ?: return null
        return groups
    }
}
