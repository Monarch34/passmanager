package com.passmanager.desktop.link

import com.passmanager.link.qr.PrivateAddress
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * The address the phone can actually reach this machine at.
 *
 * "The first non-loopback IPv4" returns a Docker bridge, a VPN tunnel or a hypervisor switch
 * on most developer machines, and none of those is on the phone's Wi-Fi. So interfaces whose
 * names give them away are skipped, only private ranges are considered (the same rule the QR
 * itself enforces), and among those the home-network ranges rank first. IPv6 is left out on
 * purpose: link-local addresses need a zone the phone cannot know, and ULA on a home network
 * is rare enough that carrying it would mostly carry confusion.
 */
object LanAddresses {

    /** Up to three private IPv4 addresses, best first; empty if this machine has none. */
    fun candidates(): List<InetAddress> {
        val found = ArrayList<Pair<InetAddress, Int>>()
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull() ?: return emptyList()
        for (ni in interfaces) {
            if (runCatching { ni.isLoopback || !ni.isUp }.getOrDefault(true)) continue
            if (isVirtual(ni)) continue
            for (address in ni.inetAddresses) {
                if (address !is Inet4Address) continue
                val literal = address.hostAddress ?: continue
                if (!PrivateAddress.isPrivate(literal)) continue
                found += address to rank(literal)
            }
        }
        return found.sortedWith(compareBy({ it.second }, { it.first.hostAddress })).map { it.first }.take(3)
    }

    /** Lower is likelier to be the real LAN. */
    private fun rank(literal: String): Int {
        val octets = PrivateAddress.parseV4(literal) ?: return 9
        return when {
            octets[0] == 192 && octets[1] == 168 -> 0
            octets[0] == 10 -> 1
            octets[0] == 172 -> 2
            else -> 3 // link-local: reachable only if the phone is link-local too
        }
    }

    private fun isVirtual(ni: NetworkInterface): Boolean {
        val label = "${ni.name} ${ni.displayName}".lowercase()
        return VirtualMarkers.any { label.contains(it) }
    }

    private val VirtualMarkers = listOf(
        "docker", "veth", "br-", "virbr", "vmnet", "vboxnet", "virtualbox", "vmware", "hyper-v", "vethernet",
        "wsl", "tun", "tap", "wg", "utun", "ppp", "bluetooth", "podman", "cni", "flannel", "tailscale",
        "zt", "npcap", "pseudo", "internal", "default switch", "host-only",
    )
}
