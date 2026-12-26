package com.passmanager.desktop.link

import com.passmanager.link.LinkSettings
import com.passmanager.link.PhoneLink
import com.passmanager.link.qr.LinkQr
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.fail

/**
 * A phone made of a `PhoneLink` and a real socket, for driving a [LinkServer] over loopback.
 *
 * Everything the machine says is queued; a test waits for the output it expects with a
 * timeout, so a stalled protocol fails in seconds rather than hanging the build. Loopback is
 * not a private address and the QR parser would refuse it, so the QR is decoded directly —
 * the address check is the parser's job and is tested there.
 */
class SocketPhone(qrText: String, settings: LinkSettings = LinkSettings(), private val clock: () -> Long = System::currentTimeMillis) {

    private val qr = Json { ignoreUnknownKeys = true }.decodeFromString(LinkQr.serializer(), qrText)
    val link = PhoneLink(qr, qrText, settings, clock())
    val outputs = LinkedBlockingQueue<PhoneLink.Output>()

    private var socket: Socket? = null
    private val lock = Any()

    /** Connects and runs the handshake's first message. */
    fun connect(address: InetAddress, port: Int, reconnect: Boolean = false) {
        val socket = Socket(address, port).also { it.tcpNoDelay = true }
        this.socket = socket
        Thread({ readLoop(socket) }, "socket-phone-read").apply { isDaemon = true }.start()
        apply(if (reconnect) link.reconnect(clock()) else link.start(clock()))
    }

    /** Drops the socket without a goodbye, as a Wi-Fi hiccup would. */
    fun cut() {
        socket?.let { runCatching { it.close() } }
        socket = null
        apply(link.disconnected(clock()))
    }

    fun act(action: (PhoneLink, Long) -> List<PhoneLink.Output>) = apply(action(link, clock()))

    /** The next output of type [T], or a failure after [seconds]. Outputs of other types are consumed. */
    inline fun <reified T : PhoneLink.Output> await(seconds: Long = 10): T {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < deadline) {
            val output = outputs.poll(200, TimeUnit.MILLISECONDS) ?: continue
            if (output is T) return output
            if (output is PhoneLink.Output.Ended) fail("session ended (${output.reason}) while waiting for ${T::class.simpleName}")
        }
        fail("no ${T::class.simpleName} within $seconds s")
    }

    private fun readLoop(socket: Socket) {
        val buffer = ByteArray(8192)
        try {
            val input = socket.getInputStream()
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) apply(link.receive(buffer.copyOf(read), clock()))
            }
        } catch (_: IOException) {
        }
        if (this.socket === socket) {
            this.socket = null
            apply(link.disconnected(clock()))
        }
    }

    private fun apply(outs: List<PhoneLink.Output>) = synchronized(lock) {
        for (output in outs) {
            when (output) {
                is PhoneLink.Output.Send -> socket?.let { s ->
                    runCatching { s.getOutputStream().apply { write(output.bytes); flush() } }
                }
                PhoneLink.Output.Close -> {
                    socket?.let { runCatching { it.close() } }
                    socket = null
                }
                else -> Unit
            }
            outputs += output
        }
    }
}
