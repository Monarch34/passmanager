package com.passmanager.pairing

import com.passmanager.link.qr.PrivateAddress

/**
 * Which of a QR's addresses this phone can reach without leaving its own network.
 *
 * A QR names up to three private addresses. "Private" is not enough to connect to one: a
 * 10.x address may equally be a host on the far side of a company VPN, and the link is for
 * the desktop on the same Wi-Fi and nothing else. So an address is only used if it lies inside
 * the subnet of one of this network's own addresses — it is *on-link*, one hop away, with no
 * router in between to have an opinion about where the packets go.
 *
 * Pure arithmetic on bytes, kept apart from the Android classes that supply them so that it
 * is proven on the build machine rather than on whichever phone happens to be plugged in.
 */
internal object LinkRoute {

    /** One of the network's own addresses and the length of its subnet prefix, in bits. */
    class Local(val address: ByteArray, val prefixLength: Int)

    /**
     * True if [candidate] is inside the subnet of [local].
     *
     * Families never match each other. A prefix of zero, or one longer than the address, is
     * refused rather than interpreted: a /0 would make every address on the Internet
     * "on-link", and no Wi-Fi network has one.
     */
    fun onLink(local: Local, candidate: ByteArray): Boolean {
        val bits = local.address.size * 8
        if (candidate.size != local.address.size) return false
        if (local.prefixLength !in 1..bits) return false

        val whole = local.prefixLength / 8
        for (i in 0 until whole) if (local.address[i] != candidate[i]) return false
        val rest = local.prefixLength % 8
        if (rest == 0) return true
        val mask = (0xff shl (8 - rest)) and 0xff
        return (local.address[whole].toInt() and mask) == (candidate[whole].toInt() and mask)
    }

    /** The first of [candidates], in the QR's own order, that is on-link with any of [locals]. */
    fun firstOnLink(candidates: List<ByteArray>, locals: List<Local>): ByteArray? =
        candidates.firstOrNull { candidate -> locals.any { onLink(it, candidate) } }

    /**
     * The bytes of an IP literal, or null if it is not one this client connects to.
     *
     * Parsed numerically by the same code that validated the QR, never through a resolver, so
     * nothing here can turn into a DNS query. IPv6 link-local addresses (`fe80::/10`) are
     * left out: they mean nothing without a scope, a QR cannot carry the phone's name for
     * its own interface, and the desktop publishes IPv4 and unique-local addresses, which need
     * none.
     */
    fun bytesOf(literal: String): ByteArray? {
        PrivateAddress.parseV4(literal)?.let { octets -> return ByteArray(4) { octets[it].toByte() } }
        val groups = PrivateAddress.parseV6(literal) ?: return null
        if (groups[0] and 0xffc0 == 0xfe80) return null
        return ByteArray(16) { i -> (groups[i / 2] shr (if (i % 2 == 0) 8 else 0)).toByte() }
    }
}
