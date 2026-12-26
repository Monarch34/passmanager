package com.passmanager.desktop.link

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
 * The sockets around a [DesktopLink].
 *
 * The machine is pure and single-owner; this is the only place that owns it. Every call into
 * it — an accepted connection, bytes read, a drop, the clock, a user action — is queued on
 * one thread, so `accept`, `receive` and `tick` can never interleave, and every `Output` the
 * machine returns is applied on that same thread: `Send` writes to the connection's socket,
 * `Close` closes it, and the rest go to [onOutputs] for the window to render.
 *
 * ### What this class does not do
 *
 * It keeps nothing. There is no buffer of frames, no log, no cache of the entry list — the
 * bytes go from the socket to the machine and back — and it holds no reference to anything
 * the machine has already destroyed. Invariant I1 of ADR-0001 is the machine's; this class
 * only has to avoid adding a place where phone data could rest, and it has none.
 *
 * One listening socket, bound to the one private address the QR names, opened when the
 * session starts and closed with it: nothing listens while nothing is pairing.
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

    /** Starts accepting. The first output the window sees is the QR. */
    fun start() {
        executor.execute { apply(link.tick(clock())) }
        onOutputs(listOf(DesktopLink.Output.ShowQr(link.qrText)))
        ticker = executor.scheduleAtFixedRate({ apply(link.tick(clock())) }, 1, 1, TimeUnit.SECONDS)
        Thread({ acceptLoop() }, "passmanager-link-accept").apply { isDaemon = true }.start()
    }

    /** Runs a user action against the machine on its thread. */
    fun submit(action: (DesktopLink, Long) -> List<DesktopLink.Output>) {
        if (closed) return
        executor.execute { apply(action(link, clock())) }
    }

    /** Ends the session, tells the phone, and releases every socket and thread. */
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
            // One machine on the network may not take every pending slot the phone needs
            // (ADR-0010 §3). Its extra connection is closed here, before the machine sees it.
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
            // The socket was closed, by us or by the peer; either way the connection is over.
        }
        buffer.fill(0)
        if (!closed) executor.execute {
            if (sockets.remove(id) != null) runCatching { socket.close() }
            apply(link.disconnected(id, clock()))
        }
    }

    /** On the link thread: sockets first, then the window. */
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
        /**
         * Binds a listening socket to [address] on a random high port and builds the session
         * around it. The socket exists before the machine so the QR can name the port.
         */
        fun open(
            name: String,
            address: InetAddress,
            settings: LinkSettings = LinkSettings(),
            clock: () -> Long = System::currentTimeMillis,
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
            )
            return LinkServer(link, serverSocket, onOutputs, clock)
        }

        /** A few pending connections; the machine caps them at four anyway. */
        private const val Backlog = 8

        /**
         * Open connections one remote address may hold: two of the machine's four pending
         * slots at most, so the phone on another address always finds one. Open rather than
         * pending, because only the machine knows which handshakes completed; the phone needs
         * two at most, its session and one reconnect (R-LINK-07).
         */
        const val MaxConnectionsPerAddress = 2
    }
}
