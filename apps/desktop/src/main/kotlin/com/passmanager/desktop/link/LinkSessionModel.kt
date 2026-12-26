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

/** What the phone is being asked for: an entry's password, or the [whole] of it. */
data class Asked(val itemId: String, val whole: Boolean)

/** Every field of one entry, for as long as its page is open. */
class Fetched(val itemId: String, val entry: EntryFields)

/**
 * The agent as the window sees it: a screen to show, a list, a status line.
 *
 * Fed by [LinkServer]'s outputs, which arrive on the link thread and are applied here on
 * [main] — the AWT thread, which is the only thread Compose state is written from. Nothing
 * here is persisted: the QR text, the SAS, the entry titles, the one password that passes
 * through on its way to the clipboard and the fields of the one entry whose page is open live
 * in these fields for exactly as long as the machine says they should, and [stop] clears all
 * of them.
 *
 * The password is the one place a `String` is unavoidable: the AWT clipboard takes nothing
 * else. It is created for the call and the `Secret` behind it is destroyed at once; the
 * clipboard is taken back after the configured interval by [SecureClipboard].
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
        /** No private network address: nothing to put in a QR. */
        data object NoNetwork : Screen
        class Pair(val qrText: String, val address: String, val port: Int) : Screen
        class EnterCode(val attemptsLeft: Int?) : Screen
        class ConfirmSas(val sas: String) : Screen
        data object Browsing : Screen
        /** The phone dropped off; the session is over if it is not back by [endsAt]. */
        class Suspended(val endsAt: TimeMark) : Screen
        /** [lockedBy] is set when this computer ended the session by locking. */
        class Ended(val reason: DesktopLink.EndReason, val lockedBy: LockCause? = null) : Screen
    }

    /** What locked the window, so the screen that is left can say it. */
    enum class LockCause { Minimised, Idle, ByHand }

    var screen by mutableStateOf<Screen>(Screen.NoNetwork)
        private set

    /** Whether there is a session to lock. */
    val holding: Boolean get() = screen == Screen.Browsing || screen is Screen.Suspended

    /**
     * What the phone sent and what it was asked for. One value, so that forgetting it is one
     * assignment and nothing added to it can be left behind ([forget]).
     */
    private data class FromPhone(
        /** Null until the list has arrived. */
        val items: List<Item>? = null,
        val wholeEntries: Boolean = false,
        val name: String? = null,
        val sas: String? = null,
        val awaiting: Asked? = null,
        /** The entry whose page is open. */
        val open: String? = null,
        /** That entry's fields, once the phone sent them. */
        val fetched: Fetched? = null,
    )

    private var held by mutableStateOf(FromPhone())

    /** The fields of an entry are erased by whatever assignment lets go of them. */
    private var phone: FromPhone
        get() = held
        set(next) {
            val before = held.fetched
            held = next
            if (before !== next.fetched) before?.entry?.destroy()
        }

    val items: List<Item> get() = phone.items.orEmpty()

    /** One line about the last thing that happened; cleared by the next thing. */
    var status by mutableStateOf<String?>(null)
        private set

    /** Whether [status] says that something was not done. */
    var refused by mutableStateOf(false)
        private set

    /** Whether the phone's list has arrived; until then an empty one means nothing. */
    val listed: Boolean get() = phone.items != null

    /** What the phone calls itself, if it said and the name is fit to show; null otherwise. */
    val phoneName: String? get() = phone.name

    /** The check number both screens showed at pairing, while the session it named lasts. */
    val sas: String? get() = phone.sas

    /** What the phone is being asked for, while it is. */
    val awaiting: Asked? get() = phone.awaiting

    /** Whether this phone can send every field of an entry; one from before 2.2.0 can't. */
    val wholeEntries: Boolean get() = phone.wholeEntries

    /** The fields of the entry whose page is open, once the phone sent them. */
    val fetched: Fetched? get() = phone.fetched

    val name: String get() = displayName

    private val scope = CoroutineScope(SupervisorJob() + main)
    private var server: LinkServer? = null
    private var lockedBy: LockCause? = null

    /** The logos the phone's entries wear, while the session lasts. */
    val brands = BrandMarks(scope, worker)

    /** Opens the listening socket and shows the QR, or says there is no network to show. */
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
            // A secret is erased whatever becomes of its output: applied, dropped, or never run
            // because the scope was cancelled first. Only the open page keeps its fields.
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

    /**
     * Ends the session on both ends and remembers why. A code nobody has scanned stays: there is
     * no session behind it to end. Minimising leaves a copied password to its own timer: the
     * window was put away to paste it.
     */
    fun lock(cause: LockCause) {
        if (screen is Screen.Pair) return clearCopied(cause)
        lockedBy = cause
        stop()
    }

    /** Ends the session and forgets everything it held. */
    fun stop() {
        server?.close()
        server = null
        forget()
        clearCopied()
    }

    /** Lets go of everything the phone sent but [kept], and of what was said about it. */
    private fun forget(kept: FromPhone = FromPhone()) {
        phone = kept
        brands.clear()
        status = null
    }

    private fun clearCopied(cause: LockCause? = lockedBy) {
        if (cause != LockCause.Minimised) clipboard.clearIfStillOurs()
    }

    /** The window has shown [status] for long enough. */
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

    /**
     * Notes which entry's page the window shows, null for none; the phone is asked nothing. The
     * fields of the page before it are forgotten.
     */
    fun open(itemId: String?) {
        if (itemId != phone.open) phone = phone.copy(open = itemId, fetched = null)
    }

    /** Asks the phone for every field of the entry, for its page. */
    fun showAll(itemId: String) {
        open(itemId)
        ask(Asked(itemId, whole = true))
    }

    /** The password goes to the clipboard: from the open page if it is there, else from the phone. */
    fun copyPassword(itemId: String) {
        val password = phone.fetched?.takeIf { it.itemId == itemId }?.entry?.values?.firstOrNull { it.field == EntryField.Password }
        if (password != null) password.text.reveal(::copied) else ask(Asked(itemId, whole = false))
    }

    /** Copies a field the window shows, [what] it is called on the page. */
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

    /**
     * Whether an output of [from] still means anything. A closed server first finishes the
     * frames it had queued, so a password or a list can arrive after [stop] cleared everything.
     * Of such a server only the end is wanted, and only while no newer one took its place.
     */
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
                    "locked" -> "The phone locked."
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
                // Pairing that stopped before the check numbers is still the owner pairing: the
                // phone says "Scan again", so a new QR is shown at once. At the check numbers
                // the phone may have said "They don't match", and a session that was ready is
                // over; there the owner decides, and nothing listens until "Pair again".
                val retry = if (screen is Screen.Pair || screen is Screen.EnterCode) retryNotice(output.reason) else null
                // Nothing listens when nothing is pairing (ADR-0001 I6, ADR-0010 §1): the
                // socket goes with the session, and a new QR opens a new one on a new port.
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
        /** Why a new QR is on screen, for the reasons that end pairing before the check numbers. */
        fun retryNotice(reason: DesktopLink.EndReason): String? = when (reason) {
            DesktopLink.EndReason.CodeTimeout -> "The code wasn't entered in time. Scan this new code to start again."
            DesktopLink.EndReason.VerifyFailed -> "The code didn't match three times. Scan this new code to start again."
            DesktopLink.EndReason.PhoneEnded -> "Your phone stopped pairing. Scan this new code to start again."
            DesktopLink.EndReason.Disconnected -> "Your phone went away while pairing. Scan this new code to start again."
            else -> null
        }

        /** The machine's host name, cleaned to what every phone accepts in a QR; a name, never an address. */
        fun machineName(hostName: String = hostName()): String =
            LinkQr.cleanName(hostName.substringBefore('.')).ifEmpty { "Desktop" }

        private fun hostName(): String = runCatching { InetAddress.getLocalHost().hostName }.getOrNull()
            ?: System.getenv("HOSTNAME") ?: System.getenv("COMPUTERNAME") ?: "Desktop"
    }
}
