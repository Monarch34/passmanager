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
 * Opens sockets to the desktop, which Android's `INTERNET` cannot confine to the local network: only on a
 * Wi-Fi or Ethernet [Network] that is not a VPN, only to an address on-link there ([LinkRoute]), and bound to
 * that network. Unbound, a socket to a private address would go through a VPN that is up, and might reach
 * somebody else's 192.168.1.20.
 */
internal class LinkNetwork(context: Context) {

    class Route(val address: InetAddress, val network: Network)

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    /**
     * Null if no Wi-Fi or Ethernet network is on-link with one of [addresses] within [timeoutMs], which
     * leaves time for Wi-Fi that was just turned on. Blocks.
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

    /** Blocks, as [routeTo] does. */
    fun dial(addresses: List<String>, port: Int): Dialled {
        val route = routeTo(addresses) ?: return Dialled.Failed.NoAnswer
        return connect(route.network.socketFactory, InetSocketAddress(route.address, port))
    }

    /** What [Request] filters by, checked again on the network in hand. */
    private fun isLocalAndNotVpn(manager: ConnectivityManager, network: Network): Boolean {
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        val local = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return local &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
    }

    companion object {
        /** [sockets] has to be the factory that binds each socket to its network. */
        fun connect(sockets: SocketFactory, address: InetSocketAddress): Dialled {
            val socket = try {
                sockets.createSocket()
            } catch (refused: IOException) {
                return if (refused.errno() == OsConstants.EPERM) Dialled.Failed.Vpn else Dialled.Failed.NoAnswer
            }
            return try {
                socket.tcpNoDelay = true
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
         * What Android refused with, the only sign of a VPN in the way: `EPERM` at the binding when
         * applications may not go around it, `EACCES` at the connection when "Block connections without VPN"
         * is on. A missing local network permission gives neither; that connection times out.
         */
        private fun IOException.errno(): Int? = (cause as? ErrnoException)?.errno

        const val SearchMs = 3_000L

        /** For a sleeping laptop's Wi-Fi. */
        const val ConnectMs = 5_000

        /** Without `INTERNET`: a network with no way out may still be the one the desktop is on. */
        private val Request: NetworkRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
    }
}
