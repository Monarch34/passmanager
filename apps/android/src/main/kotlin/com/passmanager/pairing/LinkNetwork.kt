package com.passmanager.pairing

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.system.ErrnoException
import android.system.OsConstants
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory

/**
 * Finds the network the desktop is on, and opens sockets on that network and no other.
 *
 * `INTERNET` cannot be narrowed to the local network by Android, so the narrowing is done
 * here. A socket is only ever opened
 *
 * - on a Wi-Fi or Ethernet [Network] that is **not a VPN** — never cellular, never a tunnel;
 * - **bound to that network** (`Network.socketFactory`), so the routing table cannot send it
 *   anywhere else: with a VPN up, an unbound socket to a private address leaves through the
 *   tunnel, and pairing then either fails for no visible reason or reaches a different
 *   192.168.1.20 on somebody else's network;
 * - to an address that is **on-link** with one of that network's own addresses ([LinkRoute]).
 *
 * None of this is what keeps the session confidential — the Noise handshake does that on any
 * path. It is what keeps the feature from being a way to make this phone open connections
 * to places the owner never meant.
 *
 * Looking a network up is what needs `ACCESS_NETWORK_STATE`, a normal permission granted at
 * install with no prompt. Without it there is no `Network` object to bind to, and the second
 * guarantee above cannot be had at all.
 */
internal class LinkNetwork(context: Context) {

    /** Where to dial and the network to dial it on. */
    class Route(val address: InetAddress, val network: Network)

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    /**
     * A route to the first of [addresses] this phone is on-link with, or null if no Wi-Fi or
     * Ethernet network offers one within [timeoutMs]. Blocks; call it off the main thread.
     *
     * A callback rather than `allNetworks`, which is deprecated: registering delivers every
     * matching network's link properties straight away, and the wait covers the case where
     * Wi-Fi is still coming up because the user just turned it on to do this.
     */
    fun routeTo(addresses: List<String>, timeoutMs: Long = SearchMs): Route? {
        val manager = connectivity ?: return null
        val candidates = addresses.mapNotNull(LinkRoute::bytesOf)
        if (candidates.isEmpty()) return null

        val found = AtomicReference<Route?>()
        val done = CountDownLatch(1)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                val locals = properties.linkAddresses.map { LinkRoute.Local(it.address.address, it.prefixLength) }
                val bytes = LinkRoute.firstOnLink(candidates, locals) ?: return
                if (!isLocalAndNotVpn(manager, network)) return
                if (found.compareAndSet(null, Route(InetAddress.getByAddress(bytes), network))) done.countDown()
            }
        }

        try {
            manager.registerNetworkCallback(Request, callback)
        } catch (_: SecurityException) {
            return null
        }
        try {
            done.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            runCatching { manager.unregisterNetworkCallback(callback) }
        }
        return found.get()
    }

    /** Dials [port] on the first of [addresses] this phone is on-link with, on that network. Blocks, as [routeTo] does. */
    fun dial(addresses: List<String>, port: Int): Dialled {
        val route = routeTo(addresses) ?: return Dialled.Failed.NoAnswer
        return connect(route.network.socketFactory, InetSocketAddress(route.address, port))
    }

    /** The request filters already; this is the same condition checked on the object in hand. */
    private fun isLocalAndNotVpn(manager: ConnectivityManager, network: Network): Boolean {
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        val local = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return local &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
    }

    companion object {
        /** Connects to [address] with a socket from [sockets], the factory that binds each one to its network. */
        fun connect(sockets: SocketFactory, address: InetSocketAddress): Dialled {
            val socket = try {
                sockets.createSocket()
            } catch (refused: IOException) {
                return if (refused.errno() == OsConstants.EPERM) Dialled.Failed.Vpn else Dialled.Failed.NoAnswer
            }
            return try {
                socket.tcpNoDelay = true
                socket.soTimeout = ReadTimeoutMs
                socket.connect(address, ConnectMs)
                Dialled.Connected(socket)
            } catch (refused: IOException) {
                runCatching { socket.close() }
                if (refused.errno() == OsConstants.EACCES) Dialled.Failed.OnlyThroughVpn else Dialled.Failed.NoAnswer
            } catch (_: SecurityException) {
                runCatching { socket.close() }
                Dialled.Failed.NoAnswer
            }
        }

        /**
         * The number Android refused with. No public call says what a VPN forbids; two numbers
         * do, each with one meaning in Android's network daemon at the step it is read at:
         *
         * - `EPERM` at the binding: a VPN applications may not go around holds this one's traffic.
         * - `EACCES` at the connection: "Block connections without VPN" is on, and this
         *   application is outside the VPN because the VPN is off or leaves it out.
         *
         * A computer that is off, away or not listening gives other numbers, and a missing
         * local network permission gives none: that connection only times out.
         */
        private fun IOException.errno(): Int? = (cause as? ErrnoException)?.errno

        /** Long enough for Wi-Fi that was switched on a moment ago; short enough to wait through. */
        const val SearchMs = 3_000L

        /** One hop on a LAN answers in milliseconds; five seconds is a sleeping laptop's Wi-Fi. */
        const val ConnectMs = 5_000

        /**
         * The desktop pings every 10 seconds (`LinkSettings.heartbeatMs`) and the phone
         * schedules nothing of its own (ADR-0001, 4.5): a read that waits through several
         * missed pings means the desktop is gone, and the read failing is how the phone finds out.
         */
        const val ReadTimeoutMs = 75_000

        /**
         * Wi-Fi or Ethernet, and not a VPN. `NOT_VPN` is already in a fresh builder; it is
         * stated because it is the point. `INTERNET` is removed because a network with no way
         * out — a travel router, an isolated lab — is still the network the desktop is on.
         */
        private val Request: NetworkRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
    }
}
