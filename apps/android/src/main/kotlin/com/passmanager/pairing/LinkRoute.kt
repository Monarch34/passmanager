package com.passmanager.pairing

import com.passmanager.link.qr.PrivateAddress

/**
 * Which of a QR's addresses is on-link: inside the subnet of one of this network's own addresses. That an
 * address is private is not enough, since it may be a host on the far side of a VPN.
 */
internal object LinkRoute {

    /** [prefixLength] is in bits. */
    class Local(val address: ByteArray, val prefixLength: Int)

    /** A prefix of zero is refused: it would make every address on the Internet on-link. */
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

    /** In the QR's own order. */
    fun firstOnLink(candidates: List<ByteArray>, locals: List<Local>): ByteArray? =
        candidates.firstOrNull { candidate -> locals.any { onLink(it, candidate) } }

    /**
     * Null if [literal] is not an address this client connects to. Never through a resolver, so it cannot
     * become a DNS query. IPv6 link-local (`fe80::/10`) is left out: it means nothing without a scope.
     */
    fun bytesOf(literal: String): ByteArray? {
        PrivateAddress.parseV4(literal)?.let { octets -> return ByteArray(4) { octets[it].toByte() } }
        val groups = PrivateAddress.parseV6(literal) ?: return null
        if (groups[0] and 0xffc0 == 0xfe80) return null
        return ByteArray(16) { i -> (groups[i / 2] shr (if (i % 2 == 0) 8 else 0)).toByte() }
    }
}
