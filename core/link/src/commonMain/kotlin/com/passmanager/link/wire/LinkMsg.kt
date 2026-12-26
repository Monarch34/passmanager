package com.passmanager.link.wire

import com.passmanager.domain.item.ItemCategory
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Every message after the handshake that carries no secret. Secrets travel as [SecretFrame] and [EntryPart], never as
 * JSON, so that they do not become a `String` on the way.
 *
 * An unknown `type` is answered with [Error] `unsupported`; an unknown field is ignored, so a newer peer can add one.
 */
@Serializable
public sealed interface LinkMsg {

    /** Phone → desktop, first after the handshake; consumes the QR. */
    @Serializable @SerialName("hello")
    public data class Hello(
        public val resume: String? = null,
        /** See [Capability]. */
        public val caps: List<String> = emptyList(),
        /** The phone's own name. */
        public val name: String? = null,
    ) : LinkMsg

    /** Desktop → phone. [verify] is whether the code must be typed; false on a resume. */
    @Serializable @SerialName("hello_ack")
    public data class HelloAck(
        public val verify: Boolean,
        public val heartbeatSec: Int = 30,
        public val pageBytes: Int = 32_768,
        /** See [Capability]. */
        public val caps: List<String> = emptyList(),
    ) : LinkMsg

    /** Desktop → phone: the code the user typed. */
    @Serializable @SerialName("verify")
    public data class Verify(public val code: String) : LinkMsg

    @Serializable @SerialName("verify_result")
    public data class VerifyResult(public val ok: Boolean, public val attemptsLeft: Int) : LinkMsg

    /** Phone → desktop: the user confirmed that the SAS matches. */
    @Serializable @SerialName("confirmed")
    public data object Confirmed : LinkMsg

    /** Desktop → phone, after [Confirmed] or a valid resume. */
    @Serializable @SerialName("ready")
    public data class SessionReady(public val resume: String, public val idleSec: Int) : LinkMsg

    @Serializable @SerialName("list")
    public data object ListItems : LinkMsg

    /** Pages are numbered by [seq] from 0. */
    @Serializable @SerialName("page")
    public data class ItemPage(public val seq: Int, public val last: Boolean, public val items: List<Item>) : LinkMsg

    /** Desktop → phone. Answered by a [SecretFrame] or a [Denied] with the same [req]. */
    @Serializable @SerialName("get")
    public data class GetPassword(public val req: Int, public val id: String) : LinkMsg

    /** Desktop → phone. Only to a phone with [Capability.WholeEntry]: an older one would end the session on it. */
    @Serializable @SerialName("get_entry")
    public data class GetEntry(public val req: Int, public val id: String) : LinkMsg

    /** Phone → desktop: [bytes] of fields follow as [EntryPart]s. The counts are of what stays on the phone. */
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

    /** Phone → desktop: the vault locked; the desktop clears everything. */
    @Serializable @SerialName("locked")
    public data object Locked : LinkMsg

    @Serializable @SerialName("bye")
    public data class Bye(public val reason: String) : LinkMsg

    @Serializable @SerialName("error")
    public data class Error(public val code: String) : LinkMsg
}

/** One entry as the phone's unlocked list shows it. Never add a secret field. */
@Serializable
public data class Item(
    public val id: String,
    public val title: String,
    public val username: String = "",
    public val url: String = "",
    public val category: String = ItemCategory.LOGIN.key,
    /** Older phones never send this and list only entries with a password, so the default is true. */
    public val hasPassword: Boolean = true,
) {
    /** Must hold before a peer's item reaches a screen. */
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

/** What an end says it can do in `Hello.caps` and `HelloAck.caps`. Unknown ones are ignored. */
public object Capability {
    /** A phone answers [LinkMsg.GetEntry]; a desktop shows entries that have no password. */
    public const val WholeEntry: String = "entry"
}

/** The codes of [LinkMsg.Denied]. */
public object DeniedCode {
    public const val User: String = "user"
    public const val Timeout: String = "timeout"
    public const val Busy: String = "busy"
    public const val NotFound: String = "not_found"
    public const val RateLimited: String = "rate_limited"
    public const val TooLarge: String = "too_large"
}

/** The codes of [LinkMsg.Error]. */
public object ErrorCode {
    public const val Unsupported: String = "unsupported"
    public const val Malformed: String = "malformed"
    public const val Unexpected: String = "unexpected"
}
