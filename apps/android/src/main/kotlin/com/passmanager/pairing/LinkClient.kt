package com.passmanager.pairing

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
 * The socket around a [PhoneLink]: the phone's counterpart of the desktop's `LinkServer`.
 *
 * The machine is pure and single-owner, and this is the only place that owns it. Every call
 * into it — bytes read, a drop, the clock, something the user did — is queued on one thread,
 * so `receive` and `tick` can never interleave, and every `Output` it returns is applied on
 * that same thread: `Send` writes to the socket, `Close` closes it, and all of them go to
 * [onOutputs] for the screen.
 *
 * ### One connection, redialled
 *
 * The phone is the side that dials. The first dial either reaches the desktop or the pairing
 * is reported [onUnreachable] and nothing else happens: the machine is not even built until
 * there is a socket, so none of its deadlines run while the radio is still looking for the
 * network. After that, when the machine says `Suspended` — a Wi-Fi hiccup, not an ending —
 * this redials every few seconds until the machine gives up on the session (its resume
 * window, a minute) or the session is resumed. Each redial looks the network up afresh,
 * because the `Network` a phone comes back on after a drop is a new object.
 *
 * ### What this class does not do
 *
 * It keeps nothing: no frame buffer, no log, no copy of the entry list or of a password. The
 * one secret that passes through — an approved password — arrives inside [submit]'s action
 * already owned by the machine, which seals and destroys it; this class only ever sees the
 * ciphertext it writes.
 *
 * ### Failing closed
 *
 * An exception that escapes a thread kills an Android application, and this one holds an
 * unlocked vault. So nothing thrown on the link thread is allowed to escape it: whatever it
 * was, the socket is closed, the machine is ended and the screen is told the session is over.
 * A bug here costs a pairing, not the application, and never leaves a half-dead session
 * answering requests.
 *
 * @param dial opens a connected socket to the desktop, or says why it could not; blocking, and
 *   called on a thread of its own. In the application it is [LinkNetwork]; in a test, loopback.
 */
internal class LinkClient(
    private val qr: LinkQr,
    private val qrText: String,
    private val settings: LinkSettings,
    private val dial: () -> Dialled,
    private val onOutputs: (List<PhoneLink.Output>) -> Unit,
    private val onUnreachable: (Dialled.Failed) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    /** This phone's name, said to the desktop in `Hello`. */
    private val deviceName: String? = null,
) {

    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "passmanager-link").apply { isDaemon = true }
    }

    // Touched on the link thread only, except `closed`.
    private var link: PhoneLink? = null
    private var socket: Socket? = null
    private var ticker: ScheduledFuture<*>? = null
    private var dialling = false
    @Volatile private var closed = false

    /** Dials the desktop. The first thing the screen hears is a code to show, or [onUnreachable]. */
    fun start() {
        onLinkThread { dialNow(first = true) }
    }

    /** Runs a user or application action against the machine on its thread. Ignored before the first connection. */
    fun submit(action: (PhoneLink, Long) -> List<PhoneLink.Output>) {
        onLinkThread { link?.let { apply(action(it, clock())) } }
    }

    /**
     * Sends [password] in answer to request [req]. The secret is consumed whatever happens:
     * the machine seals and destroys it, and if there is no machine left to take it — the
     * client closed between the tap and this call — it is destroyed here.
     */
    fun approve(req: Int, password: Secret) {
        val queued = onLinkThread {
            val machine = link
            if (machine == null) password.destroy() else apply(machine.approve(req, password, clock()))
        }
        if (!queued) password.destroy()
    }

    /** As [approve], for a whole [entry]. */
    fun approveEntry(req: Int, entry: EntryFields) {
        val queued = onLinkThread {
            val machine = link
            if (machine == null) entry.destroy() else apply(machine.approveEntry(req, entry, clock()))
        }
        if (!queued) entry.destroy()
    }

    /** Ends the session, tells the desktop if it can still be told, and releases the socket and the threads. */
    fun close() {
        if (closed) return
        onLinkThread {
            link?.let { apply(it.end(clock())) }
            release()
        }
        closed = true
        executor.shutdown()
    }

    /**
     * Queues [block] on the link thread, behind whatever is already there.
     *
     * Returns false once the client is closed, when the executor refuses new work; a reader
     * or dial thread finishing late must find that out quietly rather than by throwing.
     */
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

    /** Something threw on the link thread. End everything, and say so once. */
    private fun failClosed() {
        val wasOver = closed || link?.phase is PhoneLink.Phase.Ended
        closed = true
        release()
        runCatching { link?.end(clock()) }
        executor.shutdown()
        if (!wasOver) runCatching { onOutputs(listOf(PhoneLink.Output.Ended(PhoneLink.EndReason.Protocol))) }
    }

    // ── Dialling ────────────────────────────────────────────────────────────

    private fun dialNow(first: Boolean) {
        if (closed || dialling) return
        dialling = true
        Thread({
            val result = runCatching { dial() }.getOrDefault(Dialled.Failed.NoAnswer)
            // Closed while this was dialling: nobody is left to own the socket.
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
            // Built now rather than in the constructor: its handshake deadline starts here,
            // with a socket in hand, and not while the network was still being found.
            val fresh = PhoneLink(qr, qrText, settings, clock(), deviceName)
            link = fresh
            // Fixed delay, not fixed rate: a process Android froze in the background would
            // come back owing every tick it missed, and pay them all at once.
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

    // ── The socket ──────────────────────────────────────────────────────────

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
            // Closed by us, dropped by the network, or silent past the read timeout: all one ending.
        }
        buffer.fill(0)
        if (!onLinkThread { dropped(socket) }) runCatching { socket.close() }
    }

    /** The connection went away under the machine, as opposed to the machine closing it. */
    private fun dropped(socket: Socket) {
        if (this.socket !== socket) return
        this.socket = null
        runCatching { socket.close() }
        link?.let { apply(it.disconnected(clock())) }
    }

    /** On the link thread: the socket first, then the screen. */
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
        /** A drop is usually the access point changing its mind; give it a moment before asking again. */
        const val FirstRedialMs = 1_000L

        /** Between later attempts. A dial itself can take eight seconds, so this is a floor, not a period. */
        const val RedialMs = 3_000L
    }
}
