package com.passmanager.pairing

import android.os.SystemClock
import com.passmanager.crypto.Secret
import com.passmanager.link.LinkSettings
import com.passmanager.link.PhoneLink
import com.passmanager.link.qr.LinkQr
import com.passmanager.link.wire.EntryFields
import java.io.IOException
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * The socket around a [PhoneLink]. Every call into that machine and every `Output` it returns is handled on
 * one thread, so nothing in it can interleave.
 *
 * The first dial that fails is [onUnreachable], and the machine is not built until there is a socket. Once
 * it is `Suspended`, this redials until the machine resumes the session or gives it up.
 *
 * Nothing thrown on the link thread may escape it: that would end the application with the vault open.
 * Instead the socket is closed and the session ends.
 *
 * @param dial blocks, and is called on a thread of its own.
 * @param clock counts sleep too, and nobody can set it.
 */
internal class LinkClient(
    private val qr: LinkQr,
    private val qrText: String,
    private val settings: LinkSettings,
    private val dial: () -> Dialled,
    private val onOutputs: (List<PhoneLink.Output>) -> Unit,
    private val onUnreachable: (Dialled.Failed) -> Unit,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val deviceName: String? = null,
) {

    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "passmanager-link").apply { isDaemon = true }
    }

    // Used on the link thread only, except `closed`.
    private var link: PhoneLink? = null
    private var socket: Socket? = null
    private var ticker: ScheduledFuture<*>? = null
    private var dialling = false
    @Volatile private var closed = false

    /** Leads to a code to show, or to [onUnreachable]. */
    fun start() {
        onLinkThread { dialNow(first = true) }
    }

    /** Ignored before the first connection. */
    fun submit(action: (PhoneLink, Long) -> List<PhoneLink.Output>) {
        onLinkThread { link?.let { apply(action(it, clock())) } }
    }

    /** Consumes [password] whatever happens: the machine destroys it, or this does when there is none to take it. */
    fun approve(req: Int, password: Secret) {
        val queued = onLinkThread {
            val machine = link
            if (machine == null) password.destroy() else apply(machine.approve(req, password, clock()))
        }
        if (!queued) password.destroy()
    }

    /** As [approve]: [entry] is always consumed. */
    fun approveEntry(req: Int, entry: EntryFields) {
        val queued = onLinkThread {
            val machine = link
            if (machine == null) entry.destroy() else apply(machine.approveEntry(req, entry, clock()))
        }
        if (!queued) entry.destroy()
    }

    fun close() {
        if (closed) return
        onLinkThread {
            link?.let { apply(it.end(clock())) }
            release()
        }
        closed = true
        executor.shutdown()
    }

    /** False once the client is closed: a reader or a dial that finishes late has to find that out without a throw. */
    private fun onLinkThread(delayMs: Long = 0, block: () -> Unit): Boolean = try {
        val guarded = Runnable {
            try {
                block()
            } catch (_: Throwable) {
                failClosed()
            }
        }
        if (delayMs == 0L) executor.execute(guarded) else executor.schedule(guarded, delayMs, TimeUnit.MILLISECONDS)
        true
    } catch (_: RejectedExecutionException) {
        false
    }

    private fun release() {
        ticker?.cancel(false)
        ticker = null
        socket?.let { runCatching { it.close() } }
        socket = null
    }

    private fun failClosed() {
        val wasOver = closed || link?.phase is PhoneLink.Phase.Ended
        closed = true
        release()
        runCatching { link?.end(clock()) }
        executor.shutdown()
        if (!wasOver) runCatching { onOutputs(listOf(PhoneLink.Output.Ended(PhoneLink.EndReason.Protocol))) }
    }

    private fun dialNow(first: Boolean) {
        if (closed || dialling) return
        dialling = true
        Thread({
            val result = runCatching { dial() }.getOrDefault(Dialled.Failed.NoAnswer)
            // Closed while this was dialling: nobody else would close the socket.
            if (!onLinkThread { dialled(result, first) }) discard(result)
        }, "passmanager-link-dial").apply { isDaemon = true }.start()
    }

    private fun discard(result: Dialled) {
        if (result is Dialled.Connected) runCatching { result.socket.close() }
    }

    private fun dialled(result: Dialled, first: Boolean) {
        dialling = false
        val ended = link?.phase is PhoneLink.Phase.Ended
        if (closed || ended) return discard(result)
        when (result) {
            is Dialled.Failed -> if (first) onUnreachable(result) else redialLater()
            is Dialled.Connected -> connected(result.socket)
        }
    }

    private fun connected(opened: Socket) {
        socket = opened
        Thread({ readLoop(opened) }, "passmanager-link-read").apply { isDaemon = true }.start()

        val machine = link
        if (machine == null) {
            // Not in the constructor: its handshake deadline starts here, with a socket in hand.
            val fresh = PhoneLink(qr, qrText, settings, clock(), deviceName)
            link = fresh
            // Fixed delay, not rate: a process that was frozen would run every tick it missed at once.
            ticker = executor.scheduleWithFixedDelay({
                try {
                    apply(fresh.tick(clock()))
                } catch (_: Throwable) {
                    failClosed()
                }
            }, 1, 1, TimeUnit.SECONDS)
            apply(fresh.start(clock()))
        } else {
            apply(machine.reconnect(clock()))
        }
    }

    private fun redialLater() {
        if (closed || link?.phase != PhoneLink.Phase.Suspended) return
        onLinkThread(RedialMs) { dialNow(first = false) }
    }

    private fun readLoop(socket: Socket) {
        val buffer = ByteArray(8192)
        try {
            val input = socket.getInputStream()
            while (!closed) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                val bytes = buffer.copyOf(read)
                if (!onLinkThread { if (this.socket === socket) link?.let { apply(it.receive(bytes, clock())) } }) break
            }
        } catch (_: IOException) {
            // Closed by us or dropped by the network.
        }
        buffer.fill(0)
        if (!onLinkThread { dropped(socket) }) runCatching { socket.close() }
    }

    /** The connection went away, as opposed to the machine closing it. */
    private fun dropped(socket: Socket) {
        if (this.socket !== socket) return
        this.socket = null
        runCatching { socket.close() }
        link?.let { apply(it.disconnected(clock())) }
    }

    /** On the link thread. */
    private fun apply(outputs: List<PhoneLink.Output>) {
        if (outputs.isEmpty()) return
        for (output in outputs) {
            when (output) {
                is PhoneLink.Output.Send -> {
                    val current = socket ?: continue
                    try {
                        current.getOutputStream().apply {
                            write(output.bytes)
                            flush()
                        }
                    } catch (_: IOException) {
                        dropped(current)
                    }
                }
                PhoneLink.Output.Close -> {
                    socket?.let { runCatching { it.close() } }
                    socket = null
                }
                PhoneLink.Output.Suspended -> redialSoon()
                else -> Unit
            }
        }
        onOutputs(outputs)
    }

    private fun redialSoon() {
        if (closed) return
        onLinkThread(FirstRedialMs) { dialNow(first = false) }
    }

    private companion object {
        /** A drop is often over in a moment. */
        const val FirstRedialMs = 1_000L

        const val RedialMs = 3_000L
    }
}
