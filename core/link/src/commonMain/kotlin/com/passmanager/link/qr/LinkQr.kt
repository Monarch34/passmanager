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
 * The handshake's prologue is the QR's text byte for byte, not its fields: keep the scanned text, never re-encode it.
 */
@Serializable
public data class LinkQr(
    public val v: Int = Version,
    /** Private IP literals, never names. */
    public val ips: List<String>,
    public val port: Int,
    /** The desktop's X25519 public key for this session, base64url without padding. */
    public val spk: String,
    /** At most [MaxNameLength] characters, none of which [isDisguise]. */
    public val name: String,
    /** Expiry, in seconds since the Unix epoch. */
    public val exp: Long,
) {

    /** Only after [validate] has passed. */
    public fun staticKey(): ByteArray = Base64Url.decode(spk)!!

    public enum class Fault { WrongVersion, NoAddress, NotPrivateAddress, BadPort, BadKey, BadName, Expired, TooFarAhead }

    /**
     * [now] is in seconds. Both expiry checks allow [ClockSkewSeconds], since the two clocks differ. That gives nothing
     * away: the desktop destroys an expired QR's key, so a stale one cannot complete a handshake anyway.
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

    /** The valid case keeps the text: it is the prologue. */
    public sealed interface Parsed {
        public class Valid(public val qr: LinkQr, public val text: String) : Parsed
        public class Invalid(public val fault: Fault?) : Parsed
    }

    public companion object {
        public const val Version: Int = 2
        public const val MaxAddresses: Int = 3
        public const val MaxNameLength: Int = 32
        public const val MaxLifetimeSeconds: Long = 5 * 60L

        public const val ClockSkewSeconds: Long = 120L

        public const val MaxTextLength: Int = 512

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = false
            encodeDefaults = true
        }

        /**
         * [raw], a computer's host name, as a name every phone accepts; empty when nothing is left. Removes more than
         * [validate] refuses, because the phone may know a different version of Unicode.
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
                // kotlinx.serialization can throw this on truncated input.
                return Parsed.Invalid(null)
            }
            val fault = qr.validate(now)
            return if (fault == null) Parsed.Valid(qr, text) else Parsed.Invalid(fault)
        }
    }
}

@OptIn(ExperimentalEncodingApi::class)
public object Base64Url {
    private val codec = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    public fun encode(bytes: ByteArray): String = codec.encode(bytes)

    public fun decode(text: String): ByteArray? = try {
        codec.decode(text)
    } catch (_: IllegalArgumentException) {
        null
    }
}
