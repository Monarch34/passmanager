package com.passmanager.desktop.link

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.design.BrandQuery
import com.passmanager.desktop.data.SecureClipboard
import com.passmanager.desktop.ui.components.BrandMarks
import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkSettings
import com.passmanager.link.noise.Sas
import com.passmanager.link.qr.LinkQr
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.Item
import java.net.InetAddress
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing

data class Asked(val itemId: String, val whole: Boolean)

/** The fields live as long as the entry's page is open. */
class Fetched(val itemId: String, val entry: EntryFields)

/**
 * The agent as the window sees it. Compose state is written only on [main], the AWT thread. Nothing here is persisted:
 * [stop] forgets everything the phone sent.
 *
 * A copied password becomes a `String`, because the AWT clipboard takes nothing else.
 */
class LinkSessionModel(
    private val clipboard: SecureClipboard,
    private val linkSettings: () -> LinkSettings,
    private val displayName: String = machineName(),
    private val addresses: () -> List<InetAddress> = LanAddresses::candidates,
    private val open: (String, InetAddress, LinkSettings, (List<DesktopLink.Output>) -> Unit) -> LinkServer =
        { name, address, settings, onOutputs -> LinkServer.open(name, address, settings, onOutputs = onOutputs) },
    main: CoroutineDispatcher = Dispatchers.Swing,
    /** Where the list is matched against the logos; never the thread that draws. */
    worker: CoroutineDispatcher = Dispatchers.Default,
) {

    sealed interface Screen {
        data object NoNetwork : Screen
        class Pair(val qrText: String, val address: String, val port: Int) : Screen
        class EnterCode(val attemptsLeft: Int?) : Screen
        class ConfirmSas(val sas: String) : Screen
        data object Browsing : Screen
        /** Over unless the phone is back by [endsAt]. */
        class Suspended(val endsAt: TimeMark) : Screen
        /** [lockedBy] is set when this computer ended the session by locking. */
        class Ended(val reason: DesktopLink.EndReason, val lockedBy: LockCause? = null) : Screen
    }

    enum class LockCause { Minimised, Idle, ByHand }

    var screen by mutableStateOf<Screen>(Screen.NoNetwork)
        private set

    val holding: Boolean get() = screen == Screen.Browsing || screen is Screen.Suspended

    /** One value, so that [forget] can leave nothing of the phone's behind. */
    private data class FromPhone(
        /** Null until the list has arrived. */
        val items: List<Item>? = null,
        val wholeEntries: Boolean = false,
        val name: String? = null,
        val sas: String? = null,
        val awaiting: Asked? = null,
        val open: String? = null,
        val fetched: Fetched? = null,
    )

    private var held by mutableStateOf(FromPhone())

    /** Erases the fields it lets go of. */
    private var phone: FromPhone
        get() = held
        set(next) {
            val before = held.fetched
            held = next
            if (before !== next.fetched) before?.entry?.destroy()
        }

    val items: List<Item> get() = phone.items.orEmpty()

    var status by mutableStateOf<String?>(null)
        private set

    /** Whether [status] says that something was not done. */
    var refused by mutableStateOf(false)
        private set

    /** Whether the list has arrived; until then an empty one means nothing. */
    val listed: Boolean get() = phone.items != null

    /** Null when it said none, or none fit to show. */
    val phoneName: String? get() = phone.name

    val sas: String? get() = phone.sas

    val awaiting: Asked? get() = phone.awaiting

    /** False for a phone too old to send whole entries. */
    val wholeEntries: Boolean get() = phone.wholeEntries

    val fetched: Fetched? get() = phone.fetched

    val name: String get() = displayName

    private val scope = CoroutineScope(SupervisorJob() + main)
    private var server: LinkServer? = null
    private var lockedBy: LockCause? = null

    val brands = BrandMarks(scope, worker)

    fun start() {
        stop()
        lockedBy = null
        val address = addresses().firstOrNull()
        if (address == null) {
            screen = Screen.NoNetwork
            return
        }
        lateinit var opened: LinkServer
        opened = open(displayName, address, linkSettings()) { outputs ->
            // Erased whether the output is applied, dropped, or never run because the scope was cancelled. Only the open page keeps
            // its fields.
            scope.launch { outputs.forEach { if (counts(opened, it)) apply(it) } }.invokeOnCompletion {
                outputs.forEach {
                    when (it) {
                        is DesktopLink.Output.Password -> it.password.destroy()
                        is DesktopLink.Output.Entry -> if (it.entry !== phone.fetched?.entry) it.entry.destroy()
                        else -> Unit
                    }
                }
            }
        }
        server = opened
        // The text arrives as the first ShowQr output; until then the pane has the address.
        screen = Screen.Pair("", address.hostAddress, opened.port)
        opened.start()
    }

    /** A QR nobody has scanned stays. Minimising leaves a copied password to its timer: the window was put away to paste it. */
    fun lock(cause: LockCause) {
        if (screen is Screen.Pair) return clearCopied(cause)
        lockedBy = cause
        stop()
    }

    fun stop() {
        server?.close()
        server = null
        forget()
        clearCopied()
    }

    private fun forget(kept: FromPhone = FromPhone()) {
        phone = kept
        brands.clear()
        status = null
    }

    private fun clearCopied(cause: LockCause? = lockedBy) {
        if (cause != LockCause.Minimised) clipboard.clearIfStillOurs()
    }

    fun dismissStatus() {
        status = null
    }

    private fun say(text: String?, refused: Boolean = false) {
        status = text
        this.refused = refused
    }

    fun close() {
        stop()
        scope.cancel()
    }

    fun enterCode(code: String) {
        server?.submit { link, now -> link.enterCode(code.filter { it in '0'..'9' }, now) }
    }

    fun refresh() {
        server?.submit { link, now -> link.requestList(now) }
    }

    /** Which entry's page is shown, or null. Asks the phone nothing, and forgets the fields of the page before. */
    fun open(itemId: String?) {
        if (itemId != phone.open) phone = phone.copy(open = itemId, fetched = null)
    }

    fun showAll(itemId: String) {
        open(itemId)
        ask(Asked(itemId, whole = true))
    }

    /** From the open page if it has the password, else from the phone. */
    fun copyPassword(itemId: String) {
        val password = phone.fetched?.takeIf { it.itemId == itemId }?.entry?.values?.firstOrNull { it.field == EntryField.Password }
        if (password != null) password.text.reveal(::copied) else ask(Asked(itemId, whole = false))
    }

    fun copy(what: String, value: String, sensitive: Boolean) {
        clipboard.copy(value, sensitive)
        val seconds = clipboard.keepsSeconds
        say(
            when {
                !sensitive -> "$what copied."
                seconds > 0 -> "$what copied. Paste it within $seconds seconds."
                else -> "$what copied. It stays until something else is copied."
            }
        )
    }

    private fun copied(password: String) = copy("Password", password, sensitive = true)

    private fun ask(request: Asked) {
        if (phone.awaiting != null) return
        phone = phone.copy(awaiting = request)
        say(null)
        server?.submit { link, now ->
            if (request.whole) link.requestEntry(request.itemId, now) else link.requestPassword(request.itemId, now)
        }
    }

    /** A closed server still finishes the frames it had queued: of those only the end counts, and only if no newer one runs. */
    private fun counts(from: LinkServer, output: DesktopLink.Output): Boolean =
        from === server || (server == null && output is DesktopLink.Output.Ended)

    private fun apply(output: DesktopLink.Output) {
        when (output) {
            is DesktopLink.Output.ShowQr -> {
                val current = screen as? Screen.Pair
                screen = Screen.Pair(output.text, current?.address ?: server?.address?.hostAddress ?: "", current?.port ?: server?.port ?: 0)
            }
            is DesktopLink.Output.PhoneNamed -> phone = phone.copy(name = output.name)
            DesktopLink.Output.EnterCode -> {
                screen = Screen.EnterCode(null)
                status = null
            }
            is DesktopLink.Output.VerifyFailed -> {
                screen = Screen.EnterCode(output.attemptsLeft)
                status = "That wasn't the code." + when (val left = output.attemptsLeft) {
                    0 -> ""
                    1 -> " 1 try left."
                    else -> " $left tries left."
                }
            }
            is DesktopLink.Output.ShowSas -> {
                val shown = Sas.display(output.sas)
                phone = phone.copy(sas = shown)
                screen = Screen.ConfirmSas(shown)
                status = null
            }
            DesktopLink.Output.SessionReady, DesktopLink.Output.Resumed -> {
                screen = Screen.Browsing
                status = null
            }
            DesktopLink.Output.Suspended -> {
                forget(kept = FromPhone(name = phoneName, sas = sas))
                // Last: whoever sees this screen finds nothing of the phone's left.
                screen = Screen.Suspended(TimeSource.Monotonic.markNow() + linkSettings().resumeWindowMs.milliseconds)
            }
            is DesktopLink.Output.Items -> {
                phone = phone.copy(items = output.items, wholeEntries = output.wholeEntries)
                // Only a login carries an address; every other kind is known by its title.
                brands.present(output.items.map { it.id to BrandQuery(it.url, it.title) })
            }
            is DesktopLink.Output.Password -> {
                val text = output.password.reveal { bytes -> bytes.decodeToString() }
                output.password.destroy()
                phone = phone.copy(awaiting = null)
                copied(text)
            }
            is DesktopLink.Output.Entry -> {
                val stillOpen = phone.open == output.itemId
                phone = phone.copy(awaiting = null, fetched = if (stillOpen) Fetched(output.itemId, output.entry) else phone.fetched)
                if (!stillOpen) say("The fields came after you left the entry, so they were forgotten.", refused = true)
            }
            is DesktopLink.Output.Denied -> {
                phone = phone.copy(awaiting = null)
                say(refused = true, text = when (output.code) {
                    "user" -> "Denied on the phone."
                    "timeout" -> "The phone didn't answer in time."
                    "busy" -> "The phone is busy with another request."
                    "rate_limited" -> linkSettings().run {
                        "Too many requests. The phone takes one every ${passwordCooldownMs / 1_000} seconds, " +
                            "$maxPasswordsPerSession in a session."
                    }
                    "not_found" -> "The phone no longer has that entry."
                    "too_large" -> "That entry is too large to send."
                    else -> "Denied."
                })
            }
            is DesktopLink.Output.Refused -> {
                phone = phone.copy(awaiting = null)
                say(refused = true, text = when (output.reason) {
                    "busy" -> "Wait for the current request to finish."
                    "not_listed" -> "Refresh the list first."
                    else -> null
                })
            }
            is DesktopLink.Output.Ended -> {
                // Before the check numbers a new QR is shown at once. At the check numbers the phone may have said they do not match, and
                // a session that was ready is over, so there the owner decides.
                val retry = if (screen is Screen.Pair || screen is Screen.EnterCode) retryNotice(output.reason) else null
                // Nothing listens while nothing is pairing; a new QR opens a new port.
                server?.close()
                server = null
                forget()
                clearCopied()
                if (retry != null) {
                    start()
                    status = retry
                } else {
                    screen = Screen.Ended(output.reason, lockedBy)
                }
            }
            is DesktopLink.Output.Send, is DesktopLink.Output.Close -> Unit
        }
    }

    companion object {
        fun retryNotice(reason: DesktopLink.EndReason): String? = when (reason) {
            DesktopLink.EndReason.CodeTimeout -> "The code wasn't entered in time. Scan this new code to start again."
            DesktopLink.EndReason.VerifyFailed -> "The code didn't match three times. Scan this new code to start again."
            DesktopLink.EndReason.PhoneEnded -> "Your phone stopped pairing. Scan this new code to start again."
            DesktopLink.EndReason.Disconnected -> "Your phone went away while pairing. Scan this new code to start again."
            else -> null
        }

        /** Cleaned to what every phone accepts in a QR. */
        fun machineName(hostName: String = hostName()): String =
            LinkQr.cleanName(hostName.substringBefore('.')).ifEmpty { "Desktop" }

        private fun hostName(): String = runCatching { InetAddress.getLocalHost().hostName }.getOrNull()
            ?: System.getenv("HOSTNAME") ?: System.getenv("COMPUTERNAME") ?: "Desktop"
    }
}
