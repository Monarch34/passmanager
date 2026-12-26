package com.passmanager.link

import com.passmanager.crypto.Secret
import com.passmanager.crypto.constantTimeEquals
import com.passmanager.crypto.random.secureRandomBytes
import com.passmanager.crypto.wipe
import com.passmanager.link.noise.NkHandshake
import com.passmanager.link.noise.Sas
import com.passmanager.link.noise.TransportKeys
import com.passmanager.link.qr.LinkQr
import com.passmanager.link.wire.Capability
import com.passmanager.link.wire.Decoded
import com.passmanager.link.wire.DeniedCode
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.ErrorCode
import com.passmanager.link.wire.FrameReader
import com.passmanager.link.wire.Framing
import com.passmanager.link.wire.Item
import com.passmanager.link.wire.LinkMsg
import com.passmanager.link.wire.Payload
import com.passmanager.link.wire.PayloadCodec

/**
 * The phone's side of a link session, from a scanned QR to the last password.
 *
 * The same shape as [DesktopLink] — bytes and time in, outputs out, no platform — so the
 * Android application and, later, the iOS application drive the same object over their own
 * sockets, and a test drives it against the desktop machine with no socket at all.
 *
 * ### What the phone decides
 *
 * Everything that protects the vault is decided here, not on the desktop: the code is
 * drawn and checked here; the SAS is confirmed by the user here; every password leaves only
 * after [approve], and every whole entry only after [approveEntry], is called for that
 * request; and the caps — how many in a session, the cooldown, one request at a time, only
 * ids that were listed — are enforced here before the application is even asked. A desktop
 * that misbehaves gets `Denied`, and a desktop that violates the protocol gets `Bye`.
 *
 * ### Phases
 *
 * `Handshaking → AwaitingHelloAck → ShowingCode → AwaitingConfirm → Ready ⇄ Suspended →
 * Ended`. A resume skips the code and the confirmation: the desktop's static key from the
 * original QR authenticates it again.
 */
public class PhoneLink(
    private val qr: LinkQr,
    private val qrText: String,
    private val settings: LinkSettings = LinkSettings(),
    now: Long,
    /** This phone's name as its owner set it, said in `Hello` so the desktop can show it. */
    private val deviceName: String? = null,
) {

    public sealed interface Phase {
        public data object Handshaking : Phase
        public data object AwaitingHelloAck : Phase
        public data class ShowingCode(public val code: String, public val expiresAt: Long) : Phase
        public data class AwaitingConfirm(public val sas: String) : Phase
        public data object AwaitingReady : Phase
        public data object Ready : Phase
        public data object Suspended : Phase
        public data class Ended(public val reason: EndReason) : Phase
    }

    public enum class EndReason { Closed, Locked, SasMismatch, CodeExpired, VerifyFailed, DesktopEnded, Lost, Protocol }

    public sealed interface Output {
        /** Bytes to write to the socket, already framed. */
        public class Send(public val bytes: ByteArray) : Output
        public data object Close : Output
        /** Show this code; the user types it on the desktop. */
        public class ShowCode(public val code: String, public val expiresAt: Long) : Output
        /** The code was right on the desktop's side; ask the user whether the desktop shows this SAS. */
        public class ConfirmSas(public val sas: String, public val desktopName: String) : Output
        public data object SessionReady : Output
        public data object Resumed : Output
        public data object Suspended : Output
        /** The desktop wants the entry list; answer with [provideItems]. */
        public data object ListRequested : Output
        /**
         * The desktop wants one password, or the [whole] entry; answer with [approve] or
         * [approveEntry], whichever was asked for, or with [deny].
         */
        public class ApprovalRequested(
            public val req: Int,
            public val itemId: String,
            public val whole: Boolean,
            public val desktopName: String,
            public val sas: String,
        ) : Output
        /**
         * Request [req] is over without the user's answer: it timed out, or the connection or
         * the session went away under it. The approval sheet comes down; an [approve] for it
         * now would be ignored, and the screen should not offer one.
         */
        public class ApprovalWithdrawn(public val req: Int) : Output
        public class Ended(public val reason: EndReason) : Output
    }

    public var phase: Phase = Phase.Handshaking
        private set

    public val desktopName: String get() = qr.name

    private var handshake: NkHandshake? = null
    private var keys: TransportKeys? = null
    private var handshakeHash: ByteArray? = null
    private var reader = FrameReader()

    private var attemptsLeft = settings.codeAttempts
    private var sas: String? = null
    private var resumeToken: String? = null
    private var phaseEnteredAt = now
    private var suspendedAt = 0L

    /** The desktop's `HelloAck.pageBytes`, no more than it will accept. */
    private var pageBytes = PayloadCodec.MaxJsonBytes

    /** The desktop said it shows entries that have no password. */
    private var takesWholeEntries = false

    /** The entries of the last listing: whether each has a password, by id. */
    private var listed: Map<String, Boolean> = emptyMap()
    /** Null until the first listing or password: a sentinel like `Long.MIN_VALUE` overflows the subtraction. */
    private var lastListAt: Long? = null
    /** Passwords and whole entries together: a whole entry has the password in it. */
    private var passwordsServed = 0
    private var lastPasswordAt: Long? = null
    private var pending: Pending? = null
    private var pendingSince = 0L

    private class Pending(val req: Int, val whole: Boolean)

    // ── Connection lifecycle ────────────────────────────────────────────────

    /** The socket connected; returns the first handshake message to send. */
    public fun start(now: Long): List<Output> {
        check(phase == Phase.Handshaking) { "already started" }
        return beginHandshake(now)
    }

    /** The socket reconnected after a drop; the session resumes if the desktop still has it. */
    public fun reconnect(now: Long): List<Output> {
        if (phase != Phase.Suspended) return listOf(Output.Close)
        if (now - suspendedAt > settings.resumeWindowMs) return end(EndReason.Lost, notifyDesktop = false)
        reader = FrameReader()
        phase = Phase.Handshaking
        phaseEnteredAt = now
        return beginHandshake(now)
    }

    public fun receive(bytes: ByteArray, now: Long): List<Output> {
        if (phase is Phase.Ended) return listOf(Output.Close)
        val out = ArrayList<Output>()
        when (val outcome = reader.feed(bytes)) {
            FrameReader.Outcome.Malformed -> out += end(EndReason.Protocol, notifyDesktop = false)
            is FrameReader.Outcome.Frames -> for (frame in outcome.frames) {
                if (phase is Phase.Ended) break
                process(frame, now, out)
            }
        }
        return out
    }

    public fun disconnected(now: Long): List<Output> {
        keys?.destroy()
        keys = null
        handshake?.destroy()
        handshake = null
        return when (phase) {
            Phase.Ready, Phase.Suspended -> {
                if (phase == Phase.Ready) {
                    phase = Phase.Suspended
                    suspendedAt = now
                    val out = ArrayList<Output>()
                    withdrawPending(out)
                    // The desktop cleared its list on the drop and will ask again on resume;
                    // the listing cooldown is about repeated asks on one connection.
                    lastListAt = null
                    out += Output.Suspended
                    out
                } else emptyList()
            }
            is Phase.Ended -> emptyList()
            else -> end(EndReason.Lost, notifyDesktop = false)
        }
    }

    // ── User and application actions ────────────────────────────────────────

    public fun confirmSas(now: Long): List<Output> {
        if (phase !is Phase.AwaitingConfirm) return emptyList()
        phase = Phase.AwaitingReady
        phaseEnteredAt = now
        return listOf(send(LinkMsg.Confirmed))
    }

    public fun rejectSas(now: Long): List<Output> {
        if (phase !is Phase.AwaitingConfirm) return emptyList()
        return end(EndReason.SasMismatch, notifyDesktop = true)
    }

    /**
     * The application's answer to [Output.ListRequested]: every entry, paged here. A desktop
     * that cannot ask for a whole entry could do nothing with one that has no password,
     * and is not sent it.
     */
    public fun provideItems(items: List<Item>, now: Long): List<Output> {
        if (phase != Phase.Ready) return emptyList()
        val accepted = items.filter { it.isWellFormed() && (it.hasPassword || takesWholeEntries) }.take(settings.maxItems)
        listed = accepted.associate { it.id to it.hasPassword }
        val out = ArrayList<Output>()
        val pages = PayloadCodec.pages(accepted, settings.itemsPerPage, pageBytes)
        pages.forEachIndexed { index, page ->
            out += send(LinkMsg.ItemPage(seq = index, last = index == pages.lastIndex, items = page))
        }
        return out
    }

    /** The user approved sending [password] for request [req]. [password] is consumed and destroyed here. */
    public fun approve(req: Int, password: Secret, now: Long): List<Output> {
        if (!isPending(req, whole = false)) {
            password.destroy()
            return emptyList()
        }
        pending = null
        passwordsServed++
        lastPasswordAt = now
        // `use`, so that a password too long to send is destroyed as well as refused.
        return listOf(seal(password.use { PayloadCodec.encodeSecret(req, it) }))
    }

    /** The user approved sending the whole [entry] for request [req]. [entry] is consumed and destroyed here. */
    public fun approveEntry(req: Int, entry: EntryFields, now: Long): List<Output> {
        if (!isPending(req, whole = true)) {
            entry.destroy()
            return emptyList()
        }
        pending = null
        val body = PayloadCodec.encodeEntry(entry)
        entry.destroy()
        try {
            if (body.size > PayloadCodec.MaxEntryBytes) return listOf(send(LinkMsg.Denied(req, DeniedCode.TooLarge)))
            passwordsServed++
            lastPasswordAt = now
            val out = arrayListOf(send(LinkMsg.EntryComing(req, body.size, entry.previousPasswords, entry.attachments)))
            for (from in body.indices step PayloadCodec.MaxEntryPartBytes) {
                val to = minOf(from + PayloadCodec.MaxEntryPartBytes, body.size)
                out += seal(PayloadCodec.encodeEntryPart(req, body, from, to))
            }
            return out
        } finally {
            body.wipe()
        }
    }

    public fun deny(req: Int, now: Long): List<Output> {
        if (phase != Phase.Ready || pending?.req != req) return emptyList()
        pending = null
        return listOf(send(LinkMsg.Denied(req, DeniedCode.User)))
    }

    private fun isPending(req: Int, whole: Boolean): Boolean =
        phase == Phase.Ready && pending?.let { it.req == req && it.whole == whole } == true

    /** The vault locked. The desktop is told to clear everything and the session ends. */
    public fun locked(now: Long): List<Output> {
        if (phase is Phase.Ended) return emptyList()
        val out = ArrayList<Output>()
        if (keys != null && phase == Phase.Ready) out += send(LinkMsg.Locked)
        out += end(EndReason.Locked, notifyDesktop = false)
        return out
    }

    public fun end(now: Long): List<Output> = end(EndReason.Closed, notifyDesktop = true)

    // ── Time ────────────────────────────────────────────────────────────────

    public fun tick(now: Long): List<Output> {
        val out = ArrayList<Output>()
        when (val current = phase) {
            Phase.Handshaking, Phase.AwaitingHelloAck ->
                if (now - phaseEnteredAt > settings.handshakeDeadlineMs + settings.helloDeadlineMs) {
                    out += end(EndReason.Lost, notifyDesktop = false)
                }
            is Phase.ShowingCode -> if (now > current.expiresAt) out += end(EndReason.CodeExpired, notifyDesktop = true)
            is Phase.AwaitingConfirm, Phase.AwaitingReady ->
                if (now - phaseEnteredAt > settings.confirmDeadlineMs) out += end(EndReason.CodeExpired, notifyDesktop = true)
            Phase.Ready -> pending?.let { asked ->
                if (now - pendingSince > settings.approvalTimeoutMs) {
                    withdrawPending(out)
                    out += send(LinkMsg.Denied(asked.req, DeniedCode.Timeout))
                }
            }
            Phase.Suspended -> if (now - suspendedAt > settings.resumeWindowMs) out += end(EndReason.Lost, notifyDesktop = false)
            is Phase.Ended -> Unit
        }
        return out
    }

    // ── Frames ──────────────────────────────────────────────────────────────

    private fun beginHandshake(now: Long): List<Output> {
        val handshake = NkHandshake.initiator(qr.staticKey(), prologue())
        this.handshake = handshake
        val message = handshake.writeMessage(ByteArray(0)) ?: return end(EndReason.Protocol, notifyDesktop = false)
        return listOf(Output.Send(Framing.encode(message)))
    }

    private fun process(frame: ByteArray, now: Long, out: MutableList<Output>) {
        val transport = keys
        if (transport == null) {
            val handshake = handshake ?: return fail(out)
            val payload = handshake.readMessage(frame) ?: return fail(out)
            payload.destroy()
            handshakeHash?.wipe()
            handshakeHash = handshake.handshakeHash
            keys = handshake.split()
            this.handshake = null
            phase = Phase.AwaitingHelloAck
            phaseEnteredAt = now
            out += send(LinkMsg.Hello(resume = resumeToken, caps = listOf(Capability.WholeEntry), name = deviceName))
            return
        }

        val plaintext = transport.decrypt(frame) ?: return fail(out)
        val decoded = PayloadCodec.decode(plaintext)
        plaintext.destroy()
        when (decoded) {
            // Sealed under the session's keys, so the desktop wrote it: say so before ending, or
            // the desktop would wait for a resume that cannot come.
            Decoded.Malformed -> {
                out += send(LinkMsg.Error(ErrorCode.Malformed))
                out += end(EndReason.Protocol, notifyDesktop = false)
            }
            Decoded.Unsupported -> out += send(LinkMsg.Error(ErrorCode.Unsupported))
            is Decoded.Ok -> when (val payload = decoded.payload) {
                is Payload.Message -> handle(payload.message, now, out)
                // The phone never receives a secret; one arriving is a protocol violation.
                is Payload.SecretFrame -> {
                    payload.password.destroy()
                    out += end(EndReason.Protocol, notifyDesktop = true)
                }
                is Payload.EntryPart -> {
                    payload.bytes.destroy()
                    out += end(EndReason.Protocol, notifyDesktop = true)
                }
            }
        }
    }

    private fun handle(message: LinkMsg, now: Long, out: MutableList<Output>) {
        when (message) {
            is LinkMsg.Ping -> out += send(LinkMsg.Pong)
            is LinkMsg.Pong -> Unit
            is LinkMsg.HelloAck -> helloAck(message, now, out)
            is LinkMsg.Verify -> verify(message, now, out)
            is LinkMsg.SessionReady -> ready(message, now, out)
            is LinkMsg.ListItems -> {
                if (phase != Phase.Ready) return protocol(out)
                if (lastListAt?.let { now - it < settings.listCooldownMs } == true) return
                lastListAt = now
                out += Output.ListRequested
            }
            is LinkMsg.GetPassword -> asked(message.req, message.id, whole = false, now, out)
            is LinkMsg.GetEntry -> asked(message.req, message.id, whole = true, now, out)
            is LinkMsg.Bye -> out += end(EndReason.DesktopEnded, notifyDesktop = false)
            is LinkMsg.Error -> out += end(EndReason.Protocol, notifyDesktop = false)
            else -> protocol(out)
        }
    }

    private fun helloAck(ack: LinkMsg.HelloAck, now: Long, out: MutableList<Output>) {
        if (phase != Phase.AwaitingHelloAck) return protocol(out)
        pageBytes = ack.pageBytes.coerceAtMost(PayloadCodec.MaxJsonBytes)
        takesWholeEntries = Capability.WholeEntry in ack.caps
        if (ack.verify) {
            val code = drawCode()
            attemptsLeft = settings.codeAttempts
            phase = Phase.ShowingCode(code, now + settings.codeValidityMs)
            phaseEnteredAt = now
            out += Output.ShowCode(code, now + settings.codeValidityMs)
        } else {
            if (resumeToken == null) return protocol(out)
            phase = Phase.AwaitingReady
            phaseEnteredAt = now
        }
    }

    private fun verify(verify: LinkMsg.Verify, now: Long, out: MutableList<Output>) {
        val showing = phase as? Phase.ShowingCode ?: return protocol(out)
        if (now > showing.expiresAt) {
            out += end(EndReason.CodeExpired, notifyDesktop = true)
            return
        }
        attemptsLeft--
        val ok = verify.code.length == Sas.Digits &&
            constantTimeEquals(verify.code.encodeToByteArray(), showing.code.encodeToByteArray())
        if (ok) {
            val sas = Sas.from(handshakeHash!!, showing.code)
            this.sas = sas
            phase = Phase.AwaitingConfirm(sas)
            phaseEnteredAt = now
            out += send(LinkMsg.VerifyResult(ok = true, attemptsLeft = attemptsLeft))
            out += Output.ConfirmSas(sas, qr.name)
        } else {
            out += send(LinkMsg.VerifyResult(ok = false, attemptsLeft = attemptsLeft))
            if (attemptsLeft <= 0) out += end(EndReason.VerifyFailed, notifyDesktop = true)
        }
    }

    private fun ready(ready: LinkMsg.SessionReady, now: Long, out: MutableList<Output>) {
        if (phase != Phase.AwaitingReady) return protocol(out)
        val resumed = resumeToken != null
        resumeToken = ready.resume
        phase = Phase.Ready
        phaseEnteredAt = now
        out += if (resumed) Output.Resumed else Output.SessionReady
    }

    private fun asked(req: Int, id: String, whole: Boolean, now: Long, out: MutableList<Output>) {
        if (phase != Phase.Ready) return protocol(out)
        val denial = when {
            pending != null -> DeniedCode.Busy
            passwordsServed >= settings.maxPasswordsPerSession -> DeniedCode.RateLimited
            lastPasswordAt?.let { now - it < settings.passwordCooldownMs } == true -> DeniedCode.RateLimited
            // An entry listed without a password has only the whole of itself to give.
            if (whole) id !in listed else listed[id] != true -> DeniedCode.NotFound
            else -> null
        }
        if (denial != null) {
            out += send(LinkMsg.Denied(req, denial))
            return
        }
        pending = Pending(req, whole)
        pendingSince = now
        out += Output.ApprovalRequested(req, id, whole, qr.name, sas ?: "")
    }

    // ── Plumbing ────────────────────────────────────────────────────────────

    private fun prologue(): ByteArray = ("pmlink/2" + qrText).encodeToByteArray()

    /** Six uniformly random digits, by rejection sampling so no digit is favoured. */
    private fun drawCode(): String {
        while (true) {
            val bytes = secureRandomBytes(4)
            val value = ((bytes[0].toLong() and 0xff) shl 24) or ((bytes[1].toLong() and 0xff) shl 16) or
                ((bytes[2].toLong() and 0xff) shl 8) or (bytes[3].toLong() and 0xff)
            bytes.wipe()
            // 4_294_000_000 is the largest multiple of 10^6 below 2^32.
            if (value < 4_294_000_000L) return (value % 1_000_000).toString().padStart(Sas.Digits, '0')
        }
    }

    /** A protocol violation after the handshake: say so, then end. */
    private fun protocol(out: MutableList<Output>) {
        out += send(LinkMsg.Error(ErrorCode.Unexpected))
        out += end(EndReason.Protocol, notifyDesktop = false)
    }

    /** A failure the peer is told nothing about: a bad frame, a failed handshake. */
    private fun fail(out: MutableList<Output>) {
        out += end(EndReason.Protocol, notifyDesktop = false)
    }

    private fun end(reason: EndReason, notifyDesktop: Boolean): List<Output> {
        if (phase is Phase.Ended) return emptyList()
        val out = ArrayList<Output>()
        withdrawPending(out)
        if (notifyDesktop && keys != null) out += send(LinkMsg.Bye(reason.name.lowercase()))
        keys?.destroy()
        keys = null
        handshake?.destroy()
        handshake = null
        handshakeHash?.wipe()
        handshakeHash = null
        sas = null
        resumeToken = null
        listed = emptyMap()
        phase = Phase.Ended(reason)
        out += Output.Close
        out += Output.Ended(reason)
        return out
    }

    /** Drops the request in flight, if there is one, and says so to the application. */
    private fun withdrawPending(out: MutableList<Output>) {
        val req = (pending ?: return).req
        pending = null
        out += Output.ApprovalWithdrawn(req)
    }

    private fun send(message: LinkMsg): Output = seal(PayloadCodec.encode(message))

    /** [plaintext] as a frame to write; it is wiped, whatever it held. */
    private fun seal(plaintext: ByteArray): Output {
        val frame = Framing.encode(keys!!.encrypt(plaintext))
        plaintext.wipe()
        return Output.Send(frame)
    }
}
