package com.passmanager.pairing

import android.system.ErrnoException
import android.system.OsConstants
import com.passmanager.tools.ScreenRenderer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import javax.net.SocketFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * What the phone concludes from the way a dial fails. The factory stands in for
 * `Network.socketFactory`, which makes a socket and binds it to the Wi-Fi in one step.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class LinkNetworkTest {

    private val anywhere = InetSocketAddress(InetAddress.getLoopbackAddress(), 1)

    /** The exception Android throws for [errno]: a `SocketException` whose cause carries the number. */
    private fun refusal(what: String, errno: Int): IOException =
        SocketException(what).apply { initCause(ErrnoException(what, errno)) }

    /** Sockets that are made and bound, and whose connection then ends in [refused]. */
    private fun failing(refused: IOException) = factory {
        object : Socket() {
            override fun connect(endpoint: SocketAddress?, timeout: Int): Unit = throw refused
        }
    }

    private fun factory(create: () -> Socket) = object : SocketFactory() {
        override fun createSocket(): Socket = create()
        override fun createSocket(host: String?, port: Int): Socket = error("not used")
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket = error("not used")
        override fun createSocket(host: InetAddress?, port: Int): Socket = error("not used")
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket = error("not used")
    }

    @Test
    fun `R-LINK-09 a dial is stopped by the VPN when Android does not permit binding to the Wi-Fi`() {
        val sockets = factory { throw refusal("Binding socket to network 100", OsConstants.EPERM) }
        assertEquals(Dialled.Failed.Vpn, LinkNetwork.connect(sockets, anywhere))
    }

    @Test
    fun `R-LINK-09 a dial has no answer when the Wi-Fi went away before the socket was bound`() {
        val sockets = factory { throw refusal("Binding socket to network 100", OsConstants.ENONET) }
        assertEquals(Dialled.Failed.NoAnswer, LinkNetwork.connect(sockets, anywhere))
    }

    @Test
    fun `R-LINK-09 a dial has no answer when the connection and not the binding is not permitted`() {
        assertEquals(Dialled.Failed.NoAnswer, LinkNetwork.connect(failing(refusal("connect failed", OsConstants.EPERM)), anywhere))
    }

    @Test
    fun `R-LINK-09 a dial is stopped by Android when only the VPN's traffic may leave the phone`() {
        val sockets = failing(refusal("connect failed", OsConstants.EACCES))
        assertEquals(Dialled.Failed.OnlyThroughVpn, LinkNetwork.connect(sockets, anywhere))
    }

    @Test
    fun `R-LINK-09 a dial has no answer when the computer does not give one`() {
        // As Android 17 reports them; the last is also what a missing local network permission looks like.
        val unanswered = listOf(
            refusal("isConnected failed", OsConstants.ECONNREFUSED),
            refusal("isConnected failed", OsConstants.EHOSTUNREACH),
            SocketTimeoutException("failed to connect after 5000ms"),
        )
        assertEquals(emptyList(), unanswered.filter { LinkNetwork.connect(failing(it), anywhere) != Dialled.Failed.NoAnswer })
    }

    @Test
    fun `R-LINK-09 a dial is connected when the computer answers`() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val address = InetSocketAddress(server.inetAddress, server.localPort)
            assertIs<Dialled.Connected>(LinkNetwork.connect(factory { Socket() }, address)).socket.close()
        }
    }
}
