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
 * The phone's side of a link session; a pure state machine like [DesktopLink].
 *
 * Everything that protects the vault is enforced here, not on the desktop: the code check, the SAS confirmation, one
 * approval per request, and the caps.
 *
 * `Handshaking → AwaitingHelloAck → ShowingCode → AwaitingConfirm → AwaitingReady → Ready ⇄ Suspended → Ended`. A
 * resume skips the code and the SAS: the static key in the original QR authenticates the desktop again.
 */
public class PhoneLink(
    private val qr: LinkQr,
    private val qrText: String,
    private val settings: LinkSettings = LinkSettings(),
    now: Long,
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
        public class Send(public val bytes: ByteArray) : Output
        public data object Close : Output
        public class ShowCode(public val code: String, public val expiresAt: Long) : Output
        public class ConfirmSas(public val sas: String, public val desktopName: String) : Output
        public data object SessionReady : Output
        public data object Resumed : Output
        public data object Suspended : Output
        /** Answer with [provideItems]. */
        public data object ListRequested : Output
        /** Answer with [approve], or [approveEntry] when [whole], or with [deny]. */
        public class ApprovalRequested(
            public val req: Int,
            public val itemId: String,
            public val whole: Boolean,
            public val desktopName: String,
            public val sas: String,
        ) : Output
        /** Request [req] ended without the user's answer; take the approval sheet down. */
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
    /** When the last message from the desktop came. */
    private var heardAt = now
    /** From `HelloAck.heartbeatSec`: a desktop silent for longer is gone. */
    private var silenceMs = 0L

    /** The desktop's `HelloAck.pageBytes`, capped at what it can decode. */
    private var pageBytes = PayloadCodec.MaxJsonBytes

    /** The desktop shows entries that have no password. */
    private var takesWholeEntries = false

    /** From the last listing: id to whether it has a password. */
    private var listed: Map<String, Boolean> = emptyMap()
    /** Null means never. A sentinel such as `Long.MIN_VALUE` would overflow the subtraction. */
    private var lastListAt: Long? = null
    /** Whole entries count too. */
    private var passwordsServed = 0
    private var lastPasswordAt: Long? = null
    private var pending: Pending? = null
    private var pendingSince = 0L

    private class Pending(val req: Int, val whole: Boolean)

    public fun start(now: Long): List<Output> {
        check(phase == Phase.Handshaking) { "already started" }
        return beginHandshake(now)
    }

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
                    // The desktop asks for the list again right after a resume; the cooldown must not refuse it.
                    lastListAt = null
                    out += Output.Suspended
                    out
                } else emptyList()
            }
            is Phase.Ended -> emptyList()
            Phase.Handshaking, Phase.AwaitingHelloAck -> if (resumeToken == null) {
                end(EndReason.Lost, notifyDesktop = false)
            } else {
                // A redial that failed halfway. The time since the loss runs on.
                phase = Phase.Suspended
                listOf(Output.Suspended)
            }
            else -> end(EndReason.Lost, notifyDesktop = false)
        }
    }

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

    /** Entries without a password are left out for a desktop that cannot ask for whole entries. */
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

    /** [password] is consumed and destroyed here. */
    public fun approve(req: Int, password: Secret, now: Long): List<Output> {
        if (!isPending(req, whole = false)) {
            password.destroy()
            return emptyList()
        }
        pending = null
        passwordsServed++
        lastPasswordAt = now
        // `use` destroys the password even when encodeSecret refuses it as too long.
        return listOf(seal(password.use { PayloadCodec.encodeSecret(req, it) }))
    }

    /** [entry] is consumed and destroyed here. */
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

    public fun locked(now: Long): List<Output> {
        if (phase is Phase.Ended) return emptyList()
        val out = ArrayList<Output>()
        if (keys != null && phase == Phase.Ready) out += send(LinkMsg.Locked)
        out += end(EndReason.Locked, notifyDesktop = false)
        return out
    }

    public fun end(now: Long): List<Output> = end(EndReason.Closed, notifyDesktop = true)

    public fun tick(now: Long): List<Output> {
        val out = ArrayList<Output>()
        when (val current = phase) {
            Phase.Handshaking, Phase.AwaitingHelloAck ->
                if (now - phaseEnteredAt > settings.handshakeDeadlineMs + settings.helloDeadlineMs) {
                    out += Output.Close
                    out += disconnected(now)
                }
            is Phase.ShowingCode -> if (now > current.expiresAt) out += end(EndReason.CodeExpired, notifyDesktop = true)
            is Phase.AwaitingConfirm, Phase.AwaitingReady ->
                if (now - phaseEnteredAt > settings.confirmDeadlineMs) out += end(EndReason.CodeExpired, notifyDesktop = true)
            Phase.Ready -> {
                val asked = pending
                if (now - heardAt > silenceMs) {
                    out += Output.Close
                    out += disconnected(now)
                } else if (asked != null && now - pendingSince > settings.approvalTimeoutMs) {
                    withdrawPending(out)
                    out += send(LinkMsg.Denied(asked.req, DeniedCode.Timeout))
                }
            }
            Phase.Suspended -> if (now - suspendedAt > settings.resumeWindowMs) out += end(EndReason.Lost, notifyDesktop = false)
            is Phase.Ended -> Unit
        }
        return out
    }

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
        heardAt = now
        val decoded = PayloadCodec.decode(plaintext)
        plaintext.destroy()
        when (decoded) {
            // Authenticated, so the desktop wrote it. Say so before ending, or it would wait for a resume.
            Decoded.Malformed -> {
                out += send(LinkMsg.Error(ErrorCode.Malformed))
                out += end(EndReason.Protocol, notifyDesktop = false)
            }
            Decoded.Unsupported -> out += send(LinkMsg.Error(ErrorCode.Unsupported))
            is Decoded.Ok -> when (val payload = decoded.payload) {
                is Payload.Message -> handle(payload.message, now, out)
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
        silenceMs = settings.missedHeartbeats * ack.heartbeatSec.coerceIn(HeartbeatSec) * 1_000L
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

    private fun prologue(): ByteArray = ("pmlink/2" + qrText).encodeToByteArray()

    /** Rejection sampling, so that every code is equally likely. */
    private fun drawCode(): String {
        while (true) {
            val bytes = secureRandomBytes(4)
            val value = ((bytes[0].toLong() and 0xff) shl 24) or ((bytes[1].toLong() and 0xff) shl 16) or
                ((bytes[2].toLong() and 0xff) shl 8) or (bytes[3].toLong() and 0xff)
            bytes.wipe()
            if (value < 4_294_000_000L) return (value % 1_000_000).toString().padStart(Sas.Digits, '0')
        }
    }

    /** After the handshake: the desktop is told why. */
    private fun protocol(out: MutableList<Output>) {
        out += send(LinkMsg.Error(ErrorCode.Unexpected))
        out += end(EndReason.Protocol, notifyDesktop = false)
    }

    /** A bad frame or a failed handshake: the peer is told nothing. */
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

    private fun withdrawPending(out: MutableList<Output>) {
        val req = (pending ?: return).req
        pending = null
        out += Output.ApprovalWithdrawn(req)
    }

    private fun send(message: LinkMsg): Output = seal(PayloadCodec.encode(message))

    /** [plaintext] is wiped here. */
    private fun seal(plaintext: ByteArray): Output {
        val frame = Framing.encode(keys!!.encrypt(plaintext))
        plaintext.wipe()
        return Output.Send(frame)
    }

    private companion object {
        /** What the phone believes of `HelloAck.heartbeatSec`. */
        val HeartbeatSec = 10..120
    }
}
