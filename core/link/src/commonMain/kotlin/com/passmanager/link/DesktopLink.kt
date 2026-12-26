package com.passmanager.link

import com.passmanager.crypto.Secret
import com.passmanager.crypto.constantTimeEquals
import com.passmanager.crypto.ecdh.X25519
import com.passmanager.crypto.random.secureRandomBytes
import com.passmanager.crypto.wipe
import com.passmanager.link.noise.NkHandshake
import com.passmanager.link.noise.Sas
import com.passmanager.link.noise.TransportKeys
import com.passmanager.link.qr.Base64Url
import com.passmanager.link.qr.LinkQr
import com.passmanager.link.qr.isUnfitInName
import com.passmanager.link.qr.isUnseenAlone
import com.passmanager.link.wire.Capability
import com.passmanager.link.wire.Decoded
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.ErrorCode
import com.passmanager.link.wire.FrameReader
import com.passmanager.link.wire.Framing
import com.passmanager.link.wire.Item
import com.passmanager.link.wire.LinkMsg
import com.passmanager.link.wire.Payload
import com.passmanager.link.wire.PayloadCodec
import kotlin.math.abs

/**
 * The desktop's side of a link session. A pure state machine: bytes and the clock come in, every effect goes out as an
 * [Output]. It has no storage API on purpose: nothing the phone sends may be written to disk.
 *
 * `ShowingQr → AwaitingCode → AwaitingConfirm → Ready ⇄ Suspended → Ended`. Any connection may handshake while the QR is
 * shown; the first `Hello` consumes it, and later ones get `Bye(busy)` unless they resume a suspended session.
 */
public class DesktopLink(
    public val name: String,
    private val addresses: List<String>,
    private val port: Int,
    private val settings: LinkSettings = LinkSettings(),
    now: Long,
    /** For the QR's expiry, which the phone compares with its own clock. The rest counts on `now`, which nobody can set. */
    private val timeOfDay: (now: Long) -> Long = { it },
) {

    public sealed interface Phase {
        public data object ShowingQr : Phase
        public data object AwaitingCode : Phase
        public data class AwaitingConfirm(public val sas: String) : Phase
        public data object Ready : Phase
        public data object Suspended : Phase
        public data class Ended(public val reason: EndReason) : Phase
    }

    public enum class EndReason { Closed, Idle, Absolute, CodeTimeout, VerifyFailed, Disconnected, Lost, Locked, PhoneEnded, Protocol }

    public sealed interface Output {
        public class Send(public val connectionId: Int, public val bytes: ByteArray) : Output
        public class Close(public val connectionId: Int) : Output
        public class ShowQr(public val text: String) : Output
        public data object EnterCode : Output
        /** Sent only when the phone gave a name that is fit to show ([phoneName]). */
        public class PhoneNamed(public val name: String) : Output
        public class VerifyFailed(public val attemptsLeft: Int) : Output
        /** Show the SAS; the user confirms it on the phone, not here. */
        public class ShowSas(public val sas: String) : Output
        public data object SessionReady : Output
        public data object Resumed : Output
        public data object Suspended : Output
        /** The complete list, after its last page. [wholeEntries] is whether this phone answers [requestEntry]. */
        public class Items(public val items: List<Item>, public val wholeEntries: Boolean) : Output
        /** The receiver owns [password] and must destroy it. */
        public class Password(public val req: Int, public val itemId: String, public val password: Secret) : Output
        /** The receiver owns [entry] and must destroy it. */
        public class Entry(public val req: Int, public val itemId: String, public val entry: EntryFields) : Output
        public class Denied(public val req: Int, public val code: String) : Output
        /** Refused here, before reaching the phone. */
        public class Refused(public val reason: String) : Output
        public class Ended(public val reason: EndReason) : Output
    }

    private class Connection(val id: Int, val openedAt: Long, var handshake: NkHandshake?) {
        val reader = FrameReader()
        var keys: TransportKeys? = null
        var handshakeHash: ByteArray? = null
        var establishedAt: Long = 0
        var saidHello = false

        fun destroy() {
            handshake?.destroy()
            handshake = null
            keys?.destroy()
            keys = null
            handshakeHash?.wipe()
            handshakeHash = null
        }
    }

    private class Asked(val req: Int, val itemId: String, val whole: Boolean)

    private class Arriving(val entry: LinkMsg.EntryComing) {
        val body: Secret = Secret.adopt(ByteArray(entry.bytes))
        var filled = 0
    }

    public var phase: Phase = Phase.ShowingQr
        private set

    /** The exact text of the QR; it is also the handshake's prologue. */
    public var qrText: String = ""
        private set

    private var static: Secret = X25519.generatePrivateKey()
    private var qrIssuedAt: Long = now
    private var qrClockAhead: Long = 0
    private var handshakesOnThisQr = 0
    private val connections = LinkedHashMap<Int, Connection>()
    private var active: Connection? = null

    private val startedAt = now
    private var lastActivity = now
    private var phaseEnteredAt = now
    private var lastPingAt = now
    /** When the ping still waiting for its `Pong` went out; null when none is. */
    private var pingSentAt: Long? = null

    private var codeTyped: String? = null
    private var resumeToken: ByteArray? = null

    private var nextReq = 1
    private var inFlight: Asked? = null
    private var inFlightSince = 0L
    private var arriving: Arriving? = null

    private var sendsWholeEntries = false
    private var pages = ArrayList<Item>()
    private var expectedSeq = 0
    private var items: List<Item> = emptyList()

    init {
        issueQr(now)
    }

    public fun accept(connectionId: Int, now: Long): List<Output> {
        if (phase is Phase.Ended) return listOf(Output.Close(connectionId))
        if (connectionId in connections) return listOf(Output.Close(connectionId))
        val pending = connections.values.count { it !== active }
        if (pending >= settings.maxPendingConnections) return listOf(Output.Close(connectionId))

        // Counted against the QR's budget only once its handshake completes (process): counted here, anyone on the
        // network could force a new QR just by opening connections.
        connections[connectionId] = Connection(connectionId, now, NkHandshake.responder(static, prologue()))
        return emptyList()
    }

    public fun receive(connectionId: Int, bytes: ByteArray, now: Long): List<Output> {
        val connection = connections[connectionId] ?: return listOf(Output.Close(connectionId))
        val out = ArrayList<Output>()
        when (val outcome = connection.reader.feed(bytes)) {
            FrameReader.Outcome.Malformed -> drop(connection, now, out)
            is FrameReader.Outcome.Frames -> for (frame in outcome.frames) {
                if (connectionId !in connections) break
                process(connection, frame, now, out)
            }
        }
        return out
    }

    public fun disconnected(connectionId: Int, now: Long): List<Output> {
        val connection = connections[connectionId] ?: return emptyList()
        return forget(connection, now)
    }

    public fun enterCode(code: String, now: Long): List<Output> {
        if (phase != Phase.AwaitingCode) return listOf(Output.Refused("not_awaiting_code"))
        if (code.length != Sas.Digits || !code.all { it in '0'..'9' }) return listOf(Output.Refused("not_a_code"))
        val connection = active ?: return listOf(Output.Refused("no_phone"))
        codeTyped = code
        lastActivity = now
        return listOf(send(connection, LinkMsg.Verify(code)))
    }

    public fun requestList(now: Long): List<Output> {
        if (phase != Phase.Ready) return listOf(Output.Refused("not_ready"))
        val connection = active ?: return listOf(Output.Refused("no_phone"))
        lastActivity = now
        pages = ArrayList()
        expectedSeq = 0
        return listOf(send(connection, LinkMsg.ListItems))
    }

    /** Refused locally if the id was not listed or a request is in flight. */
    public fun requestPassword(itemId: String, now: Long): List<Output> = request(itemId, whole = false, now)

    /** As [requestPassword], for every field; also refused if the phone did not say it can. */
    public fun requestEntry(itemId: String, now: Long): List<Output> = request(itemId, whole = true, now)

    private fun request(itemId: String, whole: Boolean, now: Long): List<Output> {
        if (phase != Phase.Ready) return listOf(Output.Refused("not_ready"))
        val connection = active ?: return listOf(Output.Refused("no_phone"))
        if (whole && !sendsWholeEntries) return listOf(Output.Refused("not_supported"))
        if (inFlight != null) return listOf(Output.Refused("busy"))
        val item = items.firstOrNull { it.id == itemId } ?: return listOf(Output.Refused("not_listed"))
        if (!whole && !item.hasPassword) return listOf(Output.Refused("no_password"))
        val req = nextReq++
        inFlight = Asked(req, itemId, whole)
        inFlightSince = now
        lastActivity = now
        return listOf(send(connection, if (whole) LinkMsg.GetEntry(req, itemId) else LinkMsg.GetPassword(req, itemId)))
    }

    /** Also erases a half-received entry. */
    private fun forgetRequest() {
        inFlight = null
        arriving?.body?.destroy()
        arriving = null
    }

    public fun end(now: Long): List<Output> = endAll(EndReason.Closed, notifyPhone = true)

    public fun tick(now: Long): List<Output> {
        val out = ArrayList<Output>()
        if (phase is Phase.Ended) return out

        for (connection in connections.values.toList()) {
            if (connection === active) continue
            val expired = if (connection.keys == null) now - connection.openedAt > settings.handshakeDeadlineMs
            else now - connection.establishedAt > settings.helloDeadlineMs
            if (expired) drop(connection, now, out)
        }

        when (val current = phase) {
            Phase.ShowingQr -> if (now - qrIssuedAt >= settings.qrLifetimeMs || clockWasSet(now)) {
                rotateQr(keep = null, now = now, out = out)
            }
            Phase.AwaitingCode -> if (now - phaseEnteredAt > settings.codeValidityMs + settings.helloDeadlineMs) {
                out += endAll(EndReason.CodeTimeout, notifyPhone = true)
            }
            is Phase.AwaitingConfirm -> if (now - phaseEnteredAt > settings.confirmDeadlineMs + settings.helloDeadlineMs) {
                out += endAll(EndReason.CodeTimeout, notifyPhone = true)
            }
            Phase.Ready -> {
                val connection = active
                val over = isOver(now)
                when {
                    over != null -> out += endAll(over, notifyPhone = true)
                    connection == null -> Unit
                    else -> {
                        inFlight?.let { asked ->
                            if (now - inFlightSince > settings.approvalTimeoutMs + settings.helloDeadlineMs) {
                                forgetRequest()
                                out += Output.Denied(asked.req, "timeout")
                            }
                        }
                        val sent = pingSentAt
                        if (sent != null && now - sent >= settings.pongTimeoutMs) {
                            // One missed pong is enough: a false alarm costs only a resume.
                            drop(connection, now, out)
                        } else if (sent == null && now - lastPingAt >= settings.heartbeatMs) {
                            pingSentAt = now
                            lastPingAt = now
                            out += send(connection, LinkMsg.Ping)
                        }
                    }
                }
            }
            Phase.Suspended -> if (now - phaseEnteredAt > settings.resumeWindowMs) out += endAll(EndReason.Lost, notifyPhone = false)
            is Phase.Ended -> Unit
        }
        return out
    }

    private fun process(connection: Connection, frame: ByteArray, now: Long, out: MutableList<Output>) {
        val keys = connection.keys
        if (keys == null) {
            val handshake = connection.handshake ?: return drop(connection, now, out)
            val payload = handshake.readMessage(frame) ?: return drop(connection, now, out)
            payload.destroy()
            // The payload opened, so this peer saw the QR and could guess the code: count it.
            handshakesOnThisQr++
            val reply = handshake.writeMessage(ByteArray(0)) ?: return drop(connection, now, out)
            connection.handshakeHash = handshake.handshakeHash
            connection.keys = handshake.split()
            connection.handshake = null
            connection.establishedAt = now
            out += Output.Send(connection.id, Framing.encode(reply))
            if (phase == Phase.ShowingQr && handshakesOnThisQr >= settings.maxHandshakesPerQr) {
                rotateQr(keep = connection, now = now, out = out)
            }
            return
        }

        val plaintext = keys.decrypt(frame) ?: return drop(connection, now, out)
        val decoded = PayloadCodec.decode(plaintext)
        plaintext.destroy()
        when (decoded) {
            // Authenticated, so the phone wrote it. End the session: a resume would bring the same bytes back.
            Decoded.Malformed -> refuse(connection, ErrorCode.Malformed, now, out)
            Decoded.Unsupported -> out += send(connection, LinkMsg.Error(ErrorCode.Unsupported))
            is Decoded.Ok -> when (val payload = decoded.payload) {
                is Payload.Message -> handle(connection, payload.message, now, out)
                is Payload.SecretFrame -> handleSecret(connection, payload, now, out)
                is Payload.EntryPart -> entryPart(connection, payload, now, out)
            }
        }
    }

    private fun handle(connection: Connection, message: LinkMsg, now: Long, out: MutableList<Output>) {
        if (message is LinkMsg.Hello) return hello(connection, message, now, out)
        if (connection !== active) {
            out += send(connection, LinkMsg.Error(ErrorCode.Unexpected))
            return drop(connection, now, out)
        }
        when (message) {
            is LinkMsg.Ping -> out += send(connection, LinkMsg.Pong)
            is LinkMsg.Pong -> pingSentAt = null
            is LinkMsg.VerifyResult -> verifyResult(connection, message, now, out)
            is LinkMsg.Confirmed -> confirmed(connection, now, out)
            is LinkMsg.ItemPage -> page(message, now, out)
            is LinkMsg.EntryComing -> entryComing(connection, message, now, out)
            is LinkMsg.Denied -> {
                if (inFlight?.req == message.req) {
                    forgetRequest()
                    out += Output.Denied(message.req, message.code)
                }
            }
            is LinkMsg.Locked -> out += endAll(EndReason.Locked, notifyPhone = false)
            is LinkMsg.Bye -> out += endAll(EndReason.PhoneEnded, notifyPhone = false)
            is LinkMsg.Error -> out += endAll(EndReason.Protocol, notifyPhone = false)
            else -> {
                out += send(connection, LinkMsg.Error(ErrorCode.Unexpected))
                out += endAll(EndReason.Protocol, notifyPhone = false)
            }
        }
    }

    private fun hello(connection: Connection, hello: LinkMsg.Hello, now: Long, out: MutableList<Output>) {
        if (connection.saidHello) return refuse(connection, ErrorCode.Unexpected, now, out)
        connection.saidHello = true
        val token = resumeToken
        val presented = hello.resume?.let(Base64Url::decode)
        val ack = LinkMsg.HelloAck(
            verify = hello.resume == null,
            heartbeatSec = (settings.heartbeatMs / 1000).toInt(),
            caps = listOf(Capability.WholeEntry),
        )

        val resumes = token != null && presented != null && constantTimeEquals(token, presented)
        if (resumes) {
            // Not only in [tick]: after a sleep the phone may be here first.
            isOver(now)?.let {
                out += send(connection, LinkMsg.Bye(it.name.lowercase()))
                out += endAll(it, notifyPhone = false)
                return
            }
            // The phone gave the old connection up first, as when this computer slept.
            if (phase == Phase.Ready) active?.let { drop(it, now, out) }
        }

        when {
            phase == Phase.ShowingQr && hello.resume == null -> {
                adopt(connection, now, out)
                phase = Phase.AwaitingCode
                phaseEnteredAt = now
                lastActivity = now
                sendsWholeEntries = Capability.WholeEntry in hello.caps
                out += send(connection, ack)
                phoneName(hello.name)?.let { out += Output.PhoneNamed(it) }
                out += Output.EnterCode
            }
            phase == Phase.Suspended && resumes -> {
                adopt(connection, now, out)
                phase = Phase.Ready
                phaseEnteredAt = now
                lastActivity = now
                lastPingAt = now
                pingSentAt = null
                sendsWholeEntries = Capability.WholeEntry in hello.caps
                out += send(connection, ack)
                out += send(connection, LinkMsg.SessionReady(rotateResumeToken(), (settings.idleMs / 1000).toInt()))
                out += Output.Resumed
                out += requestList(now)
            }
            else -> {
                out += send(connection, LinkMsg.Bye("busy"))
                drop(connection, now, out)
            }
        }
    }

    /** Why a session has to end by now, or null. */
    private fun isOver(now: Long): EndReason? = when {
        now - startedAt >= settings.absoluteMs -> EndReason.Absolute
        now - lastActivity >= settings.idleMs -> EndReason.Idle
        else -> null
    }

    private fun verifyResult(connection: Connection, result: LinkMsg.VerifyResult, now: Long, out: MutableList<Output>) {
        val code = codeTyped
        if (phase != Phase.AwaitingCode || code == null) {
            out += send(connection, LinkMsg.Error(ErrorCode.Unexpected))
            out += endAll(EndReason.Protocol, notifyPhone = false)
            return
        }
        codeTyped = null
        if (result.ok) {
            val sas = Sas.from(connection.handshakeHash!!, code)
            phase = Phase.AwaitingConfirm(sas)
            phaseEnteredAt = now
            out += Output.ShowSas(sas)
        } else {
            out += Output.VerifyFailed(result.attemptsLeft)
            if (result.attemptsLeft <= 0) out += endAll(EndReason.VerifyFailed, notifyPhone = false)
        }
    }

    private fun confirmed(connection: Connection, now: Long, out: MutableList<Output>) {
        if (phase !is Phase.AwaitingConfirm) {
            out += send(connection, LinkMsg.Error(ErrorCode.Unexpected))
            out += endAll(EndReason.Protocol, notifyPhone = false)
            return
        }
        phase = Phase.Ready
        phaseEnteredAt = now
        lastActivity = now
        lastPingAt = now
        pingSentAt = null
        out += send(connection, LinkMsg.SessionReady(rotateResumeToken(), (settings.idleMs / 1000).toInt()))
        out += Output.SessionReady
        out += requestList(now)
    }

    private fun page(page: LinkMsg.ItemPage, now: Long, out: MutableList<Output>) {
        if (phase != Phase.Ready) return
        val wellFormed = page.seq == expectedSeq &&
            page.items.size <= settings.itemsPerPage &&
            pages.size + page.items.size <= settings.maxItems &&
            page.items.all { it.isWellFormed() }
        if (!wellFormed) {
            out += endAll(EndReason.Protocol, notifyPhone = true)
            return
        }
        pages.addAll(page.items)
        expectedSeq++
        lastActivity = now
        if (page.last) {
            items = pages.toList()
            pages = ArrayList()
            expectedSeq = 0
            out += Output.Items(items, sendsWholeEntries)
        }
    }

    private fun handleSecret(connection: Connection, frame: Payload.SecretFrame, now: Long, out: MutableList<Output>) {
        val current = inFlight
        if (connection !== active || phase != Phase.Ready || current == null || current.whole || current.req != frame.req) {
            frame.password.destroy()
            out += send(connection, LinkMsg.Error(ErrorCode.Unexpected))
            return
        }
        forgetRequest()
        lastActivity = now
        out += Output.Password(frame.req, current.itemId, frame.password)
    }

    private fun entryComing(connection: Connection, coming: LinkMsg.EntryComing, now: Long, out: MutableList<Output>) {
        val expected = phase == Phase.Ready && arriving == null && inFlight?.let { it.whole && it.req == coming.req } == true
        val sane = coming.bytes in 0..PayloadCodec.MaxEntryBytes && coming.previousPasswords >= 0 && coming.attachments >= 0
        if (!expected || !sane) return refuse(connection, ErrorCode.Unexpected, now, out)
        arriving = Arriving(coming)
        // Only a title: no parts will follow.
        if (coming.bytes == 0) entryArrived(connection, now, out)
    }

    private fun entryPart(connection: Connection, part: Payload.EntryPart, now: Long, out: MutableList<Output>): Unit = part.bytes.use { bytes ->
        val coming = arriving
        if (connection !== active || coming == null || coming.entry.req != part.req || bytes.size > coming.body.size - coming.filled) {
            return refuse(connection, ErrorCode.Unexpected, now, out)
        }
        bytes.reveal { from -> coming.body.reveal { from.copyInto(it, coming.filled) } }
        coming.filled += bytes.size
        if (coming.filled == coming.body.size) entryArrived(connection, now, out)
    }

    private fun entryArrived(connection: Connection, now: Long, out: MutableList<Output>) {
        val asked = inFlight ?: return
        val came = arriving ?: return
        val values = PayloadCodec.decodeEntry(came.body) ?: return refuse(connection, ErrorCode.Malformed, now, out)
        forgetRequest()
        lastActivity = now
        out += Output.Entry(asked.req, asked.itemId, EntryFields(values, came.entry.previousPasswords, came.entry.attachments))
    }

    private fun prologue(): ByteArray = ("pmlink/2" + qrText).encodeToByteArray()

    /**
     * Handshakes still waiting are closed: [issueQr] destroys the key they began under. [keep] has finished its
     * handshake and goes on to say hello.
     */
    private fun rotateQr(keep: Connection?, now: Long, out: MutableList<Output>) {
        for (other in connections.values.toList()) {
            if (other !== keep && other.handshake != null) drop(other, now, out)
        }
        issueQr(now)
        out += Output.ShowQr(qrText)
    }

    /** The phone would find the QR on the screen expired, or from the future. */
    private fun clockWasSet(now: Long): Boolean = abs(timeOfDay(now) - now - qrClockAhead) > ClockStepMs

    private fun issueQr(now: Long) {
        static.destroy()
        static = X25519.generatePrivateKey()
        qrIssuedAt = now
        qrClockAhead = timeOfDay(now) - now
        handshakesOnThisQr = 0
        qrText = LinkQr(
            ips = addresses,
            port = port,
            spk = Base64Url.encode(X25519.publicKey(static)),
            name = name,
            exp = timeOfDay(now) / 1000 + settings.qrLifetimeMs / 1000,
        ).encode()
    }

    private fun adopt(connection: Connection, now: Long, out: MutableList<Output>) {
        for (other in connections.values.toList()) {
            if (other !== connection) drop(other, now, out)
        }
        active = connection
    }

    private fun rotateResumeToken(): String {
        resumeToken?.wipe()
        val token = secureRandomBytes(32)
        resumeToken = token
        return Base64Url.encode(token)
    }

    private fun suspend(now: Long) {
        phase = Phase.Suspended
        phaseEnteredAt = now
        forgetRequest()
        pages = ArrayList()
        expectedSeq = 0
        items = emptyList()
    }

    /**
     * Reports a protocol error and closes. The phone ends on that error, so on the session's own connection the session
     * ends too, rather than waiting for a resume that cannot come.
     */
    private fun refuse(connection: Connection, code: String, now: Long, out: MutableList<Output>) {
        out += send(connection, LinkMsg.Error(code))
        if (connection === active) out += endAll(EndReason.Protocol, notifyPhone = false)
        else drop(connection, now, out)
    }

    private fun drop(connection: Connection, now: Long, out: MutableList<Output>) {
        out += Output.Close(connection.id)
        out += forget(connection, now)
    }

    /**
     * Losing the session's own connection suspends a ready session, but ends one still pairing: its code and SAS belong
     * to that connection's handshake.
     */
    private fun forget(connection: Connection, now: Long): List<Output> {
        connections.remove(connection.id)
        connection.destroy()
        if (connection !== active) return emptyList()
        active = null
        return when (phase) {
            Phase.Ready -> {
                suspend(now)
                listOf(Output.Suspended)
            }
            Phase.AwaitingCode, is Phase.AwaitingConfirm -> endAll(EndReason.Disconnected, notifyPhone = false)
            else -> emptyList()
        }
    }

    private fun endAll(reason: EndReason, notifyPhone: Boolean): List<Output> {
        if (phase is Phase.Ended) return emptyList()
        val out = ArrayList<Output>()
        val connection = active
        if (notifyPhone && connection?.keys != null) out += send(connection, LinkMsg.Bye(reason.name.lowercase()))
        active = null
        for (each in connections.values.toList()) {
            connections.remove(each.id)
            each.destroy()
            out += Output.Close(each.id)
        }
        static.destroy()
        resumeToken?.wipe()
        resumeToken = null
        codeTyped = null
        forgetRequest()
        pages = ArrayList()
        items = emptyList()
        phase = Phase.Ended(reason)
        out += Output.Ended(reason)
        return out
    }

    private fun send(connection: Connection, message: LinkMsg): Output =
        Output.Send(connection.id, Framing.encode(connection.keys!!.encrypt(PayloadCodec.encode(message))))

    public companion object {
        public const val MaxPhoneNameLength: Int = 64

        /** Below what the phone lets two clocks differ by. */
        private const val ClockStepMs = 60_000L

        /**
         * [raw] trimmed, or null when it is not fit to show beside the check number: too long, blank, or holding a character
         * that could make it read as something else. Such a name is dropped whole, not cleaned.
         */
        public fun phoneName(raw: String?): String? {
            val name = raw?.trim() ?: return null
            if (name.all { it.isUnseenAlone } || name.length > MaxPhoneNameLength) return null
            return name.takeUnless { text -> text.any { it.isUnfitInName } }
        }
    }

}
