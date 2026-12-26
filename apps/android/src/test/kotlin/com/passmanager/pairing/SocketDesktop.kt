package com.passmanager.pairing

import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkSettings
import com.passmanager.link.qr.LinkQr
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.fail

/**
 * A desktop made of the real `DesktopLink` and a real listening socket on loopback, for
 * driving the phone's [LinkClient] the way a computer on the Wi-Fi would.
 *
 * The mirror image of the desktop application's own `SocketPhone`: that one proves the
 * desktop's sockets against the phone's machine, this one proves the phone's sockets against
 * the desktop's. Everything the machine says is queued, and a test waits for the output it
 * expects with a timeout, so a stalled protocol fails in seconds instead of hanging the build.
 *
 * Loopback is not a private address and the QR parser refuses it — rightly. So the QR this
 * desktop draws names a private address it is not actually at, which the real parser accepts,
 * and the client is handed a dialler that goes to [port] on loopback instead: exactly the seam
 * the application fills with a Wi-Fi-bound socket. The QR's text is the handshake prologue on
 * both ends either way, so nothing about the cryptography is faked.
 */
internal class SocketDesktop(settings: LinkSettings = LinkSettings()) {

    private val lock = Any()
    private val server = ServerSocket().apply { bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)) }
    private val sockets = ConcurrentHashMap<Int, Socket>()
    private val nextId = AtomicInteger(1)

    val port: Int = server.localPort
    val link = DesktopLink("test-pc", listOf("192.168.1.20"), port, settings, System.currentTimeMillis())
    val qrText: String = link.qrText
    val qr: LinkQr = (LinkQr.parse(qrText, System.currentTimeMillis() / 1000) as LinkQr.Parsed.Valid).qr
    val outputs = LinkedBlockingQueue<DesktopLink.Output>()

    @Volatile private var closed = false
    @Volatile var refusing = false

    init {
        Thread({ acceptLoop() }, "socket-desktop-accept").apply { isDaemon = true }.start()
        Thread({
            while (!closed) {
                Thread.sleep(200)
                act { link, now -> link.tick(now) }
            }
        }, "socket-desktop-tick").apply { isDaemon = true }.start()
    }

    /** A dialler for [LinkClient]: a plain socket to this desktop, or no answer while [refusing]. */
    fun dialler(): () -> Dialled = {
        if (refusing) Dialled.Failed.NoAnswer
        else try {
            Dialled.Connected(Socket(InetAddress.getLoopbackAddress(), port).also { it.tcpNoDelay = true })
        } catch (_: IOException) {
            Dialled.Failed.NoAnswer
        }
    }

    /** Runs [action] against the machine. One caller at a time: the machine is single-owner. */
    fun act(action: (DesktopLink, Long) -> List<DesktopLink.Output>): Unit = synchronized(lock) {
        apply(action(link, System.currentTimeMillis()))
    }

    /** Drops every connection without a goodbye, as a Wi-Fi hiccup would. */
    fun cut() {
        for ((id, socket) in sockets) {
            sockets.remove(id)
            runCatching { socket.close() }
            act { link, now -> link.disconnected(id, now) }
        }
    }

    fun close() {
        closed = true
        runCatching { server.close() }
        act { link, now -> link.end(now) }
        for (socket in sockets.values) runCatching { socket.close() }
    }

    /** The next output of type [T], or a failure after [seconds]. Outputs of other types are consumed. */
    inline fun <reified T : DesktopLink.Output> await(seconds: Long = 10): T {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < deadline) {
            val output = outputs.poll(200, TimeUnit.MILLISECONDS) ?: continue
            if (output is T) return output
            if (output is DesktopLink.Output.Ended) fail("desktop ended (${output.reason}) while waiting for ${T::class.simpleName}")
        }
        fail("no ${T::class.simpleName} from the desktop within $seconds s")
    }

    private fun acceptLoop() {
        while (!closed) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            val id = nextId.getAndIncrement()
            sockets[id] = socket
            act { link, now -> link.accept(id, now) }
            Thread({ readLoop(id, socket) }, "socket-desktop-read-$id").apply { isDaemon = true }.start()
        }
    }

    private fun readLoop(id: Int, socket: Socket) {
        val buffer = ByteArray(8192)
        try {
            val input = socket.getInputStream()
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) {
                    val bytes = buffer.copyOf(read)
                    act { link, now -> link.receive(id, bytes, now) }
                }
            }
        } catch (_: IOException) {
        }
        if (sockets.remove(id) != null) {
            runCatching { socket.close() }
            act { link, now -> link.disconnected(id, now) }
        }
    }

    private fun apply(outs: List<DesktopLink.Output>) {
        for (output in outs) {
            when (output) {
                is DesktopLink.Output.Send -> sockets[output.connectionId]?.let { socket ->
                    runCatching { socket.getOutputStream().apply { write(output.bytes); flush() } }
                }
                is DesktopLink.Output.Close -> sockets.remove(output.connectionId)?.let { runCatching { it.close() } }
                else -> Unit
            }
            outputs += output
        }
    }
}
