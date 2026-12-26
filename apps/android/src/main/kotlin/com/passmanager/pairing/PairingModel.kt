package com.passmanager.pairing

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.VaultItem
import com.passmanager.link.LinkCatalog
import com.passmanager.link.LinkSettings
import com.passmanager.link.PhoneLink
import com.passmanager.link.noise.Sas
import com.passmanager.link.qr.LinkQr
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.Item
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The desktop link as the phone's screens see it: which screen to show, and at most one
 * password or whole entry waiting for a yes or a no.
 *
 * Fed by [LinkClient]'s outputs, which arrive on the link thread and are applied here on the
 * main thread — the only thread Compose state is written from. Everything that protects the
 * vault is decided below this class, in `PhoneLink`: the code, the confirmation, the caps,
 * the one request at a time. What is decided *here* is what the owner is told and asked, and
 * two rules about the vault:
 *
 * - **The approval sheet names the entry from the phone's own vault.** The desktop sends an
 *   identifier; the title on the sheet is looked up here, so a desktop cannot ask for one
 *   entry while displaying the name of another. An identifier that no longer resolves — the
 *   entry was deleted after it was listed — is denied without asking anyone.
 * - **What is sent is read at the moment of the tap, as bytes, and handed straight to the
 *   machine**, which seals and destroys it. It is never text here and is never kept.
 *
 * Sessions are foreground-only (ADR-0001, decision 5): the vault's key is destroyed when the
 * application leaves the screen, and [vaultLocked] ends the session in the same breath and
 * tells the desktop to forget what it holds.
 *
 * @param vault the unlocked vault's items, or nothing when it is locked.
 * @param countAttachments finds how many files an entry has, off this thread, and says so on it.
 * @param dialer for a scanned QR, the way to open a socket to that desktop ([LinkNetwork]).
 * @param scope a main-thread scope that lives as long as the screens do.
 */
class PairingModel internal constructor(
    private val vault: () -> List<VaultItem>,
    private val dialer: (LinkQr) -> (() -> Dialled),
    private val scope: CoroutineScope,
    private val settings: LinkSettings = LinkSettings(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** This phone's name, so the desktop says whom it is talking to. */
    private val deviceName: String? = null,
    private val countAttachments: (VaultItem, (Int) -> Unit) -> Unit = { _, found -> found(0) },
) {

    sealed interface Screen {
        /** No pairing in progress and no session; the application shows the vault. */
        data object Off : Screen
        /** The camera is looking for the desktop's QR. [hint] says why the last one was refused. */
        class Scanning(val hint: String?) : Screen
        class Connecting(val desktop: String) : Screen
        /** The code to type on the desktop. */
        class ShowCode(val code: String, val desktop: String) : Screen
        /** Both screens show [sas]; the owner says whether they match. */
        class ConfirmSas(val sas: String, val desktop: String) : Screen
        /** A live session. [reconnecting] while the socket is down and being redialled. */
        class Active(val desktop: String, val sas: String, val reconnecting: Boolean) : Screen
        /** It is over, and [message] says why. */
        /** [connected] is false when no session came of it. */
        class Ended(val message: String, val connected: Boolean = true) : Screen
    }

    /** One password the desktop is asking for, or a [whole] entry, named from this phone's vault. */
    class Approval(
        val req: Int,
        val itemId: String,
        val title: String,
        val subtitle: String,
        val desktop: String,
        val sas: String,
        val whole: Whole? = null,
    )

    /** What a whole entry is, which of its fields would go, and how many files would stay. */
    class Whole(val category: ItemCategory, val fields: List<EntryField>, internal val attachments: Int = 0)

    var screen by mutableStateOf<Screen>(Screen.Off)
        private set

    var approval by mutableStateOf<Approval?>(null)
        private set

    /** Passwords and whole entries sent in this session, for the session screen to say. */
    var sent by mutableIntStateOf(0)
        private set

    /** The title of the last entry anything of was sent, so a send nobody tapped for is still seen. */
    var lastSent by mutableStateOf<String?>(null)
        private set

    /**
     * Whether requests for a password are answered without asking (ADR-0001, decision 3). A
     * whole entry is always asked about (R-LINK-20).
     *
     * Off whenever a session starts, and it dies with the session: it is never a setting,
     * because a desktop paired next week is not the desktop that was trusted today. What it
     * removes is the tap and nothing else — the entry must still be one that was listed, one
     * request at a time, at most twenty in the session and ten seconds apart, all of which the
     * machine enforces before this class is asked anything.
     */
    var sendsWithoutAsking by mutableStateOf(false)
        private set

    /** True from the scan to the end of the session: the list screen says so, and leads back here. */
    val isLive: Boolean get() = client != null

    /** A session is running and its computer is there: false while the connection is lost and being redialled. */
    val isConnected: Boolean get() = (screen as? Screen.Active)?.reconnecting == false

    // State, so that [isLive] recomposes whoever reads it.
    private var client by mutableStateOf<LinkClient?>(null)
    /** The request whose attachments are being counted; not its number, which the next session has too. */
    private var counting: PhoneLink.Output.ApprovalRequested? = null
    private var desktop = ""
    private var sas = ""

    // ── What the owner does ─────────────────────────────────────────────────

    /** Opens the scanner, or returns to the session that is already running. */
    fun open() {
        if (client == null) screen = Screen.Scanning(null)
    }

    /**
     * The scanner read [text]. True if it is a desktop's QR and the connection has begun, which
     * is the scanner's cue to stop; false leaves it scanning, with a line saying why.
     */
    fun scanned(text: String): Boolean {
        if (client != null || screen !is Screen.Scanning) return false
        return when (val parsed = LinkQr.parse(text, clock() / 1000)) {
            is LinkQr.Parsed.Invalid -> {
                screen = Screen.Scanning(refusal(parsed.fault))
                false
            }
            is LinkQr.Parsed.Valid -> {
                connect(parsed.qr, parsed.text)
                true
            }
        }
    }

    fun confirmSas() {
        client?.submit { link, now -> link.confirmSas(now) }
    }

    fun rejectSas() {
        client?.submit { link, now -> link.rejectSas(now) }
    }

    /** The owner tapped Send. */
    fun approve() {
        val current = approval ?: return
        approval = null
        send(current.req, current.itemId, current.whole)
    }

    /** Turns sending without asking on or off, for the session that is live now. */
    fun sendWithoutAsking(enabled: Boolean) {
        if (client != null) sendsWithoutAsking = enabled
    }

    fun deny() {
        val current = approval ?: return
        approval = null
        client?.submit { link, now -> link.deny(current.req, now) }
    }

    /** Ends the session from this side and returns to the vault. */
    fun disconnect() {
        release()
        screen = Screen.Off
    }

    /** Leaves the scanner or an ended session's last screen. A live session is not touched. */
    fun dismiss() {
        if (client == null) screen = Screen.Off
    }

    /**
     * The vault is locking. Tells the desktop to clear what it holds, ends the session, and
     * leaves nothing on this side for the lock screen to come back to.
     *
     * Called *before* the vault's key is destroyed, so that the order on the wire is the order
     * of events: locked, then gone.
     */
    fun vaultLocked() {
        client?.submit { link, now -> link.locked(now) }
        release()
        screen = Screen.Off
    }

    /**
     * The application is going off the screen, and the lock that follows may come too late to be
     * told (R-LINK-17). The reason is for an owner who is back before it locked. A scanner has nobody
     * to tell, and stays: the question whether it may use the camera is asked over it.
     */
    fun leaving() {
        if (!isLive) return
        vaultLocked()
        screen = Screen.Ended(LeftTheApp)
    }

    // ── What the machine says ───────────────────────────────────────────────

    private fun connect(qr: LinkQr, qrText: String) {
        desktop = qr.name
        sas = ""
        sent = 0
        lastSent = null
        sendsWithoutAsking = false
        screen = Screen.Connecting(desktop)
        var opened: LinkClient? = null
        opened = LinkClient(
            qr = qr,
            qrText = qrText,
            settings = settings,
            dial = dialer(qr),
            onOutputs = { outputs -> scope.launch { if (client === opened) outputs.forEach(::apply) } },
            onUnreachable = { why -> scope.launch { if (client === opened) unreachable(why) } },
            clock = clock,
            deviceName = deviceName,
        )
        client = opened
        opened.start()
    }

    private fun apply(output: PhoneLink.Output) {
        when (output) {
            is PhoneLink.Output.ShowCode -> screen = Screen.ShowCode(output.code, desktop)
            is PhoneLink.Output.ConfirmSas -> {
                sas = Sas.display(output.sas)
                screen = Screen.ConfirmSas(sas, desktop)
            }
            PhoneLink.Output.SessionReady, PhoneLink.Output.Resumed -> screen = Screen.Active(desktop, sas, reconnecting = false)
            PhoneLink.Output.Suspended -> screen = Screen.Active(desktop, sas, reconnecting = true)
            PhoneLink.Output.ListRequested -> {
                val entries = LinkCatalog.entries(vault())
                client?.submit { link, now -> link.provideItems(entries, now) }
            }
            is PhoneLink.Output.ApprovalRequested -> ask(output)
            is PhoneLink.Output.ApprovalWithdrawn -> {
                if (approval?.req == output.req) approval = null
                if (counting?.req == output.req) counting = null
            }
            is PhoneLink.Output.Ended -> {
                val connected = screen is Screen.Active
                release()
                ending(output.reason)?.let { screen = Screen.Ended(it, connected) }
            }
            is PhoneLink.Output.Send, PhoneLink.Output.Close -> Unit
        }
    }

    private fun ask(request: PhoneLink.Output.ApprovalRequested) {
        val item = vault().firstOrNull { it.id.value == request.itemId }
        val entry = item?.let(LinkCatalog::entry)
        // It is gone, or has lost its password, since it was listed.
        if (item == null || entry == null || (!request.whole && !entry.hasPassword)) {
            client?.submit { link, now -> link.deny(request.req, now) }
            return
        }
        if (sendsWithoutAsking && !request.whole) {
            send(request.req, request.itemId, whole = null)
            return
        }
        fun show(whole: Whole?) {
            approval = approvalOf(request, entry, whole)
        }
        if (!request.whole) return show(null)
        val fields = LinkCatalog.fields(item, attachments = 0)
        // Refused by the machine, with the reason; the owner is not asked for what can't be done.
        if (!fields.fits()) {
            client?.approveEntry(request.req, fields)
            return
        }
        fields.destroy()
        counting = request
        countAttachments(item) { attachments ->
            if (counting === request) {
                counting = null
                show(Whole(item.payload.category, fields.values.map { it.field }, attachments))
            }
        }
    }

    private fun approvalOf(request: PhoneLink.Output.ApprovalRequested, entry: Item, whole: Whole?) =
        Approval(
            req = request.req,
            itemId = request.itemId,
            title = entry.title,
            subtitle = entry.username.ifEmpty { entry.url },
            desktop = desktop,
            sas = sas,
            whole = whole,
        )

    /**
     * Reads the password, or the [whole] entry, now, as bytes, and hands it straight to the
     * machine, which seals and destroys it. An entry that is gone, or has lost its password
     * since it was listed, is a denial.
     */
    private fun send(req: Int, itemId: String, whole: Whole?) {
        val client = client ?: return
        val item = vault().firstOrNull { it.id.value == itemId }
        val password = if (whole == null) item?.let(LinkCatalog::password) else null
        when {
            item != null && whole != null -> client.approveEntry(req, LinkCatalog.fields(item, whole.attachments))
            item != null && password != null -> client.approve(req, password)
            else -> return client.submit { link, now -> link.deny(req, now) }
        }
        sent++
        lastSent = item.payload.title
    }

    private fun unreachable(why: Dialled.Failed) {
        release()
        screen = Screen.Ended(
            when (why) {
                Dialled.Failed.NoAnswer ->
                    "The computer couldn't be reached. Check that this phone is on the same Wi-Fi network as it, " +
                        "not on mobile data, and not on a guest network that keeps devices apart."
                Dialled.Failed.Vpn ->
                    "A VPN on this phone is blocking the connection to the computer. Turn the VPN off while you use " +
                        "the computer, or exclude PassManager in the VPN's own app. Then scan again."
                Dialled.Failed.OnlyThroughVpn ->
                    "Android is set to block every connection on this phone that doesn't go through the VPN. In Android's " +
                        "VPN settings, turn off \"Block connections without VPN\" while you use the computer. Then scan again."
            },
            connected = false,
        )
    }

    private fun release() {
        client?.close()
        client = null
        approval = null
        counting = null
        sendsWithoutAsking = false
    }

    private fun refusal(fault: LinkQr.Fault?): String = when (fault) {
        null -> "That isn't a PassManager pairing code."
        LinkQr.Fault.Expired -> "That code has expired. The computer shows a new one every five minutes."
        LinkQr.Fault.TooFarAhead -> "That code is dated in the future. Check the clock on this phone and on the computer."
        LinkQr.Fault.WrongVersion -> "That code is from a different version of PassManager. Update it on both devices."
        // A computer whose application predates LinkQr.cleanName sends its host name as it is, and
        // would send the same one again: scanning again is no way out of this one.
        LinkQr.Fault.BadName ->
            "That computer's name can't be shown safely. Update PassManager on the computer or rename the " +
                "computer, then scan its new code."
        // Four ways for a code to be unusable, and one thing to do about each: the owner cannot
        // mend a port or a key, only scan again.
        LinkQr.Fault.NoAddress, LinkQr.Fault.NotPrivateAddress, LinkQr.Fault.BadPort,
        LinkQr.Fault.BadKey -> "That code is damaged. Scan the one your computer is showing now."
    }

    /**
     * What the last screen says about a session that ended, or null for none. The owner ends a
     * session here by disconnecting or by locking, and either has already put the screen away.
     */
    private fun ending(reason: PhoneLink.EndReason): String? = when (reason) {
        PhoneLink.EndReason.Closed, PhoneLink.EndReason.Locked -> null
        PhoneLink.EndReason.SasMismatch ->
            "You said the numbers didn't match, so the connection was dropped. Nothing was sent. If it happens " +
                "again on a network you trust, something on that network is interfering."
        PhoneLink.EndReason.CodeExpired -> "The code wasn't entered in time."
        PhoneLink.EndReason.VerifyFailed -> "The wrong code was entered too many times."
        PhoneLink.EndReason.DesktopEnded -> "The computer ended the session."
        PhoneLink.EndReason.Lost -> "The connection was lost and didn't come back."
        PhoneLink.EndReason.Protocol ->
            "The computer didn't accept the connection. Scan the code it's showing now."
    }

    companion object {
        internal const val LeftTheApp = "You left the app, so the session ended."

        /** The model as the application uses it: sockets only on the desktop's own network. */
        fun forApplication(
            context: Context,
            scope: CoroutineScope,
            vault: () -> List<VaultItem>,
            countAttachments: (VaultItem, (Int) -> Unit) -> Unit,
        ): PairingModel {
            val network = LinkNetwork(context.applicationContext)
            return PairingModel(
                vault = vault,
                dialer = { qr -> { network.dial(qr.ips, qr.port) } },
                scope = scope,
                deviceName = deviceName(context),
                countAttachments = countAttachments,
            )
        }

        /**
         * The name the owner gave this phone in Settings ("About phone"), or its model when there
         * is none. Read when the pairing model is built, so a rename shows from the next model,
         * not the next pairing; no permission is needed for either.
         */
        private fun deviceName(context: Context): String =
            android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
                ?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
    }
}
