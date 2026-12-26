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
 * A `PhoneLink` on a real socket. The QR is decoded directly, because the parser refuses loopback: it is no private
 * address.
 */
class SocketPhone(qrText: String, settings: LinkSettings = LinkSettings(), private val clock: () -> Long = System::currentTimeMillis) {

    private val qr = Json { ignoreUnknownKeys = true }.decodeFromString(LinkQr.serializer(), qrText)
    val link = PhoneLink(qr, qrText, settings, clock())
    val outputs = LinkedBlockingQueue<PhoneLink.Output>()

    private var socket: Socket? = null
    private val lock = Any()

    fun connect(address: InetAddress, port: Int, reconnect: Boolean = false) {
        val socket = Socket(address, port).also { it.tcpNoDelay = true }
        this.socket = socket
        Thread({ readLoop(socket) }, "socket-phone-read").apply { isDaemon = true }.start()
        apply(if (reconnect) link.reconnect(clock()) else link.start(clock()))
    }

    /** Drops the socket without a goodbye. */
    fun cut() {
        socket?.let { runCatching { it.close() } }
        socket = null
        apply(link.disconnected(clock()))
    }

    fun act(action: (PhoneLink, Long) -> List<PhoneLink.Output>) = apply(action(link, clock()))

    /** Fails after [seconds]. Outputs of other types are consumed. */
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
