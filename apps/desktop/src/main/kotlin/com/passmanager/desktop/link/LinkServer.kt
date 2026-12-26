package com.passmanager.desktop.link

import com.passmanager.desktop.data.steadyMillis
import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkSettings
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The sockets around a [DesktopLink]. The machine is not thread-safe, so every call into it and every output it returns
 * is handled on one thread. Keeps nothing of the phone's: no buffer, no log.
 *
 * It listens only while a session lives, on the one private address the QR names.
 */
class LinkServer private constructor(
    private val link: DesktopLink,
    private val serverSocket: ServerSocket,
    private val onOutputs: (List<DesktopLink.Output>) -> Unit,
    private val clock: () -> Long,
) {

    val address: InetAddress = serverSocket.inetAddress
    val port: Int = serverSocket.localPort

    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "passmanager-link").apply { isDaemon = true }
    }
    private val sockets = ConcurrentHashMap<Int, Socket>()
    private val nextId = AtomicInteger(1)
    private var ticker: ScheduledFuture<*>? = null
    @Volatile private var closed = false

    fun start() {
        executor.execute { apply(link.tick(clock())) }
        onOutputs(listOf(DesktopLink.Output.ShowQr(link.qrText)))
        ticker = executor.scheduleAtFixedRate({ apply(link.tick(clock())) }, 1, 1, TimeUnit.SECONDS)
        Thread({ acceptLoop() }, "passmanager-link-accept").apply { isDaemon = true }.start()
    }

    fun submit(action: (DesktopLink, Long) -> List<DesktopLink.Output>) {
        if (closed) return
        executor.execute { apply(action(link, clock())) }
    }

    fun close() {
        if (closed) return
        closed = true
        ticker?.cancel(false)
        runCatching { serverSocket.close() }
        executor.execute {
            apply(link.end(clock()))
            for (socket in sockets.values) runCatching { socket.close() }
            sockets.clear()
        }
        executor.shutdown()
    }

    private fun acceptLoop() {
        while (!closed) {
            val socket = try {
                serverSocket.accept()
            } catch (_: IOException) {
                break
            }
            // One address may not take every pending slot the phone needs; this is closed before the machine sees it.
            val from = socket.inetAddress
            if (sockets.values.count { it.inetAddress == from } >= MaxConnectionsPerAddress) {
                try {
                    socket.close()
                } catch (_: IOException) {
                    // Closing is all that was wanted; a socket that fails to close is gone too.
                }
                continue
            }
            val id = nextId.getAndIncrement()
            runCatching { socket.tcpNoDelay = true }
            sockets[id] = socket
            executor.execute {
                apply(link.accept(id, clock()))
                if (sockets.containsKey(id)) {
                    Thread({ readLoop(id, socket) }, "passmanager-link-$id").apply { isDaemon = true }.start()
                }
            }
        }
    }

    private fun readLoop(id: Int, socket: Socket) {
        val buffer = ByteArray(8192)
        try {
            val input = socket.getInputStream()
            while (!closed) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                val bytes = buffer.copyOf(read)
                executor.execute { apply(link.receive(id, bytes, clock())) }
            }
        } catch (_: IOException) {
            // Closed by us or by the peer: the connection is over.
        }
        buffer.fill(0)
        if (!closed) executor.execute {
            if (sockets.remove(id) != null) runCatching { socket.close() }
            apply(link.disconnected(id, clock()))
        }
    }

    /** Only on the link thread. */
    private fun apply(outputs: List<DesktopLink.Output>) {
        if (outputs.isEmpty()) return
        for (output in outputs) {
            when (output) {
                is DesktopLink.Output.Send -> {
                    val socket = sockets[output.connectionId] ?: continue
                    try {
                        socket.getOutputStream().apply {
                            write(output.bytes)
                            flush()
                        }
                    } catch (_: IOException) {
                        sockets.remove(output.connectionId)
                        runCatching { socket.close() }
                        apply(link.disconnected(output.connectionId, clock()))
                    }
                }
                is DesktopLink.Output.Close -> {
                    sockets.remove(output.connectionId)?.let { runCatching { it.close() } }
                }
                else -> Unit
            }
        }
        onOutputs(outputs)
    }

    companion object {
        /** The socket comes first, so that the QR can name its port. */
        fun open(
            name: String,
            address: InetAddress,
            settings: LinkSettings = LinkSettings(),
            clock: () -> Long = ::steadyMillis,
            onOutputs: (List<DesktopLink.Output>) -> Unit,
        ): LinkServer {
            val serverSocket = ServerSocket()
            serverSocket.reuseAddress = false
            serverSocket.bind(InetSocketAddress(address, 0), Backlog)
            val link = DesktopLink(
                name = name,
                addresses = listOf(address.hostAddress),
                port = serverSocket.localPort,
                settings = settings,
                now = clock(),
                timeOfDay = { System.currentTimeMillis() },
            )
            return LinkServer(link, serverSocket, onOutputs, clock)
        }

        private const val Backlog = 8

        /** Leaves two of the machine's four pending slots to other addresses. A phone needs two: its session and one reconnect. */
        const val MaxConnectionsPerAddress = 2
    }
}
