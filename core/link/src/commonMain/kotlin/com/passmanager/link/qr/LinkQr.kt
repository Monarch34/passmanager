package com.passmanager.link.qr

import com.passmanager.crypto.ecdh.X25519
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * What the desktop shows and the phone scans.
 *
 * Everything the phone needs to reach the desktop and to know it reached the right one:
 * where it is and the key that only the right desktop can answer to. It expires in minutes
 * because a photographed QR must not be a standing invitation.
 *
 * There is deliberately no commitment to the desktop's handshake ephemeral here. A relay
 * attacker is defeated by the SAS binding the phone's code (see `Sas`), which fixes both
 * handshakes before the attacker can learn the code; a commitment would add a field, a
 * single-use ephemeral to manage, and no security.
 *
 * The JSON text of the QR — byte for byte as encoded — is the handshake's prologue. Both
 * ends hash the text, not the fields, so there is no canonical form to get wrong: the
 * desktop hashes what it drew and the phone hashes what it scanned, and if those differ
 * the handshake fails at the first message.
 */
@Serializable
public data class LinkQr(
    public val v: Int = Version,
    /** Up to three private IP literals the desktop is reachable at. Never a name. */
    public val ips: List<String>,
    public val port: Int,
    /** The desktop's per-session static X25519 public key, base64url without padding. */
    public val spk: String,
    /** A display name for the approval sheet; at most [MaxNameLength] characters, none of which [isDisguise]. */
    public val name: String,
    /** Expiry, seconds since the Unix epoch; at most [MaxLifetimeSeconds] ahead. */
    public val exp: Long,
) {

    /** The public key bytes. Only meaningful after [validate] has passed. */
    public fun staticKey(): ByteArray = Base64Url.decode(spk)!!

    /** Why a scanned QR was refused. Shown to the user in those words, never logged with the QR. */
    public enum class Fault { WrongVersion, NoAddress, NotPrivateAddress, BadPort, BadKey, BadName, Expired, TooFarAhead }

    /**
     * Checks a scanned QR against the phone's clock, [now] in seconds.
     *
     * The two expiry checks allow [ClockSkewSeconds] either way, because they compare the
     * desktop's clock with the phone's and the two are never the same clock. Without the
     * allowance a phone one second behind its desktop refuses every freshly drawn QR as
     * "too far ahead". Nothing is given up by it: what ends a QR is the desktop, which drops
     * the static key the QR names when it expires, so a stale QR cannot complete a handshake
     * whatever the phone thinks of its date. This check is a courtesy — it turns a photographed
     * old code into a sentence instead of a failed connection.
     */
    public fun validate(now: Long): Fault? = when {
        v != Version -> Fault.WrongVersion
        ips.isEmpty() || ips.size > MaxAddresses -> Fault.NoAddress
        ips.any { !PrivateAddress.isPrivate(it) } -> Fault.NotPrivateAddress
        port !in 1024..65535 -> Fault.BadPort
        Base64Url.decode(spk)?.size != X25519.KeySize -> Fault.BadKey
        name.all { it.isUnseenAlone } || name.length > MaxNameLength || name.any { it.isDisguise } -> Fault.BadName
        exp < now - ClockSkewSeconds -> Fault.Expired
        exp > now + MaxLifetimeSeconds + ClockSkewSeconds -> Fault.TooFarAhead
        else -> null
    }

    public fun encode(): String = json.encodeToString(serializer(), this)

    /** How parsing a scanned text turned out. The valid case keeps the text: it is the prologue. */
    public sealed interface Parsed {
        public class Valid(public val qr: LinkQr, public val text: String) : Parsed
        public class Invalid(public val fault: Fault?) : Parsed
    }

    public companion object {
        public const val Version: Int = 2
        public const val MaxAddresses: Int = 3
        public const val MaxNameLength: Int = 32
        public const val MaxLifetimeSeconds: Long = 5 * 60L

        /** How far the desktop's clock and the phone's may disagree before a QR is refused. */
        public const val ClockSkewSeconds: Long = 120L

        /** A QR longer than this is not one of ours. */
        public const val MaxTextLength: Int = 512

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = false
            encodeDefaults = true
        }

        /**
         * [raw], a computer's host name, as a name every phone accepts: without any
         * character that [isUnseenAlone] or [isUnfitInName]. Empty when nothing is left.
         *
         * More is taken out here than [validate] refuses, so what one side sends the other
         * takes even when the two know different versions of Unicode.
         */
        public fun cleanName(raw: String): String =
            raw.filterNot { it.isUnseenAlone || it.isUnfitInName }.take(MaxNameLength)

        public fun parse(text: String, now: Long): Parsed {
            if (text.isEmpty() || text.length > MaxTextLength) return Parsed.Invalid(null)
            val qr = try {
                json.decodeFromString(serializer(), text)
            } catch (_: SerializationException) {
                return Parsed.Invalid(null)
            } catch (_: IllegalArgumentException) {
                return Parsed.Invalid(null)
            } catch (_: IndexOutOfBoundsException) {
                // kotlinx.serialization can throw this on truncated input (R-LINK-05)
                return Parsed.Invalid(null)
            }
            val fault = qr.validate(now)
            return if (fault == null) Parsed.Valid(qr, text) else Parsed.Invalid(fault)
        }
    }
}

/** base64url without padding, the encoding every binary field of the QR uses. */
@OptIn(ExperimentalEncodingApi::class)
public object Base64Url {
    private val codec = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    public fun encode(bytes: ByteArray): String = codec.encode(bytes)

    /** Null for anything that is not base64url. */
    public fun decode(text: String): ByteArray? = try {
        codec.decode(text)
    } catch (_: IllegalArgumentException) {
        null
    }
}
