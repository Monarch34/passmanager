package com.passmanager.link.wire

import com.passmanager.domain.item.ItemCategory
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Every message the two ends exchange after the handshake, except the two that carry an
 * entry's secrets.
 *
 * JSON, as the vault body is, and for the same reason: the encoding has to be stable forever
 * and identical on three platforms, and `kotlinx-serialization` emits declaration order
 * deterministically. Each message is small — the largest is a page of entries, capped by
 * the sender — and none of them is secret, which is why they may be strings at all. The
 * password travels separately as a [SecretFrame] and a whole entry's fields as [EntryPart]s,
 * never as JSON, so neither is a `String` on the receiving end before it is shown or copied.
 *
 * The `type` discriminator is closed: a `type` nobody here knows decodes to nothing and is
 * answered with [Error] `unsupported`, so a newer peer cannot make an older one act on a
 * message it half-understood. Unknown *fields* inside a known message are ignored, so a
 * newer peer can add one.
 */
@Serializable
public sealed interface LinkMsg {

    /** Phone → desktop, first message after the handshake; consumes the QR. */
    @Serializable @SerialName("hello")
    public data class Hello(
        public val resume: String? = null,
        /** What this phone can do beyond the first version of the protocol ([Capability]). */
        public val caps: List<String> = emptyList(),
        /** The phone's own name, as its owner set it, for the desktop to say whom it talks to. */
        public val name: String? = null,
    ) : LinkMsg

    /** Desktop → phone. `verify` says whether the code must be entered (false on a resume). */
    @Serializable @SerialName("hello_ack")
    public data class HelloAck(
        public val verify: Boolean,
        public val heartbeatSec: Int = 30,
        public val pageBytes: Int = 32_768,
        /** What this desktop can do beyond the first version of the protocol ([Capability]). */
        public val caps: List<String> = emptyList(),
    ) : LinkMsg

    /** Desktop → phone: the code the user typed. */
    @Serializable @SerialName("verify")
    public data class Verify(public val code: String) : LinkMsg

    @Serializable @SerialName("verify_result")
    public data class VerifyResult(public val ok: Boolean, public val attemptsLeft: Int) : LinkMsg

    /** Phone → desktop: the user looked at both screens and the SAS matched. */
    @Serializable @SerialName("confirmed")
    public data object Confirmed : LinkMsg

    /** Desktop → phone after `Confirmed` (or a valid resume): the session is on. */
    @Serializable @SerialName("ready")
    public data class SessionReady(public val resume: String, public val idleSec: Int) : LinkMsg

    @Serializable @SerialName("list")
    public data object ListItems : LinkMsg

    /** One page of entries. `last` closes the listing; pages are ordered by `seq` from 0. */
    @Serializable @SerialName("page")
    public data class ItemPage(public val seq: Int, public val last: Boolean, public val items: List<Item>) : LinkMsg

    /** Desktop → phone. `req` is echoed by the answer, which is a [SecretFrame] or a [Denied]. */
    @Serializable @SerialName("get")
    public data class GetPassword(public val req: Int, public val id: String) : LinkMsg

    /**
     * Desktop → phone: every field of one entry. Only to a phone that said [Capability.WholeEntry]:
     * an older one answers a message it does not know with an [Error], which ends the session.
     */
    @Serializable @SerialName("get_entry")
    public data class GetEntry(public val req: Int, public val id: String) : LinkMsg

    /**
     * Phone → desktop: request [req] was approved, and its fields follow as [EntryPart]s that
     * are [bytes] long together. The two counts are of what is not sent.
     */
    @Serializable @SerialName("entry")
    public data class EntryComing(
        public val req: Int,
        public val bytes: Int,
        public val previousPasswords: Int = 0,
        public val attachments: Int = 0,
    ) : LinkMsg

    @Serializable @SerialName("denied")
    public data class Denied(public val req: Int, public val code: String) : LinkMsg

    @Serializable @SerialName("ping")
    public data object Ping : LinkMsg

    @Serializable @SerialName("pong")
    public data object Pong : LinkMsg

    /** Phone → desktop: the vault locked; the desktop clears everything it holds. */
    @Serializable @SerialName("locked")
    public data object Locked : LinkMsg

    @Serializable @SerialName("bye")
    public data class Bye(public val reason: String) : LinkMsg

    @Serializable @SerialName("error")
    public data class Error(public val code: String) : LinkMsg
}

/**
 * One entry as the list shows it. Never a `SecretText` field: this is what the phone shows
 * on an unlocked screen, and the desktop may show no more.
 */
@Serializable
public data class Item(
    public val id: String,
    public val title: String,
    public val username: String = "",
    public val url: String = "",
    public val category: String = ItemCategory.LOGIN.key,
    /** Whether [LinkMsg.GetPassword] has something to bring. A phone that never says so lists only entries with one. */
    public val hasPassword: Boolean = true,
) {
    /** Bounds a peer's page before any of it reaches a screen. */
    public fun isWellFormed(): Boolean =
        id.isNotEmpty() && id.length <= MaxIdLength &&
            title.length <= MaxTitleLength &&
            username.length <= MaxTitleLength &&
            url.length <= MaxUrlLength &&
            ItemCategory.ofKey(category) != null

    public companion object {
        public const val MaxIdLength: Int = 128
        public const val MaxTitleLength: Int = 256
        public const val MaxUrlLength: Int = 2048
    }
}

/** What an end can say it does in `Hello.caps` and `HelloAck.caps`. One nobody here knows is ignored. */
public object Capability {
    /** A phone: it answers [LinkMsg.GetEntry]. A desktop: it shows entries that have no password. */
    public const val WholeEntry: String = "entry"
}

/** The reasons a [LinkMsg.Denied] can carry. Strings on the wire, named here so neither end invents one. */
public object DeniedCode {
    public const val User: String = "user"
    public const val Timeout: String = "timeout"
    public const val Locked: String = "locked"
    public const val Busy: String = "busy"
    public const val NotFound: String = "not_found"
    public const val RateLimited: String = "rate_limited"
    /** The entry is longer than [PayloadCodec.MaxEntryBytes]. */
    public const val TooLarge: String = "too_large"
}

/** The reasons a [LinkMsg.Error] can carry. */
public object ErrorCode {
    public const val Unsupported: String = "unsupported"
    public const val Malformed: String = "malformed"
    public const val Unexpected: String = "unexpected"
}
