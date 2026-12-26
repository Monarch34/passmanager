package com.passmanager.pairing

import android.content.Context
import android.os.SystemClock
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
 * The desktop link as the screens see it. [LinkClient]'s outputs arrive on the link thread and are applied
 * here on the main thread. The rules that protect the vault are `PhoneLink`'s, except two:
 *
 * - The approval sheet names the entry from this phone's vault, so a desktop cannot ask for one entry while
 *   showing the name of another.
 * - What is sent is read at the moment of the tap, as bytes, and handed to the machine, which destroys it.
 *
 * @param vault nothing when the vault is locked.
 * @param countAttachments counts off this thread, and answers on it.
 * @param scope a main-thread scope that lives as long as the screens do.
 * @param timeOfDay for the QR's expiry, which the computer wrote by its own clock.
 * @param clock for the session's waits (see [LinkClient]).
 */
class PairingModel internal constructor(
    private val vault: () -> List<VaultItem>,
    private val dialer: (LinkQr) -> (() -> Dialled),
    private val scope: CoroutineScope,
    private val settings: LinkSettings = LinkSettings(),
    private val timeOfDay: () -> Long = System::currentTimeMillis,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val deviceName: String? = null,
    private val countAttachments: (VaultItem, (Int) -> Unit) -> Unit = { _, found -> found(0) },
    /** The owner used the computer. A list is not that: it asks for one by itself. */
    private val onUse: () -> Unit = {},
) {

    sealed interface Screen {
        data object Off : Screen
        /** [hint] says why the last code was refused. */
        class Scanning(val hint: String?) : Screen
        class Connecting(val desktop: String) : Screen
        class ShowCode(val code: String, val desktop: String) : Screen
        class ConfirmSas(val sas: String, val desktop: String) : Screen
        class Active(val desktop: String, val sas: String, val reconnecting: Boolean) : Screen
        /** [connected] is false when no session came of it. */
        class Ended(val message: String, val connected: Boolean = true) : Screen
    }

    /** [whole] is null when only the password is asked for. */
    class Approval(
        val req: Int,
        val itemId: String,
        val title: String,
        val subtitle: String,
        val desktop: String,
        val sas: String,
        val whole: Whole? = null,
    )

    /** [fields] are those that would go; [attachments] is how many files would stay. */
    class Whole(val category: ItemCategory, val fields: List<EntryField>, internal val attachments: Int = 0)

    var screen by mutableStateOf<Screen>(Screen.Off)
        private set

    var approval by mutableStateOf<Approval?>(null)
        private set

    var sent by mutableIntStateOf(0)
        private set

    /** The title of the last entry something was sent of, so that a send nobody tapped for is seen. */
    var lastSent by mutableStateOf<String?>(null)
        private set

    /**
     * Whether a password is sent without asking (ADR-0001, decision 3); a whole entry never is (R-LINK-20).
     * Ends with the session and is not a setting: next week's desktop is not the one trusted today.
     */
    var sendsWithoutAsking by mutableStateOf(false)
        private set

    /** From the scan to the end of the session. */
    val isLive: Boolean get() = client != null

    /** False while the connection is lost and being redialled. */
    val isConnected: Boolean get() = (screen as? Screen.Active)?.reconnecting == false

    // State, so that [isLive] recomposes whoever reads it.
    private var client by mutableStateOf<LinkClient?>(null)
    /** The request whose attachments are being counted; not its number, which the next session has too. */
    private var counting: PhoneLink.Output.ApprovalRequested? = null
    /** The last request ran out. Until the owner is back no other is use: a computer could go on asking by itself. */
    private var unanswered = false
    private var desktop = ""
    private var sas = ""

    fun open() {
        if (client == null) screen = Screen.Scanning(null)
    }

    /** True if [text] is a desktop's QR and the connection has begun: the scanner's cue to stop. */
    fun scanned(text: String): Boolean {
        if (client != null || screen !is Screen.Scanning) return false
        return when (val parsed = LinkQr.parse(text, timeOfDay() / 1000)) {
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

    fun approve() {
        val current = approval ?: return
        approval = null
        send(current.req, current.itemId, current.whole)
    }

    fun ownerIsHere() {
        unanswered = false
    }

    fun sendWithoutAsking(enabled: Boolean) {
        if (client != null) sendsWithoutAsking = enabled
    }

    fun deny() {
        val current = approval ?: return
        approval = null
        client?.submit { link, now -> link.deny(current.req, now) }
    }

    fun disconnect() {
        release()
        screen = Screen.Off
    }

    /** A live session is not touched. */
    fun dismiss() {
        if (client == null) screen = Screen.Off
    }

    /** Called before the vault's key is destroyed, so that the desktop is told to clear what it holds. */
    fun vaultLocked() {
        client?.submit { link, now -> link.locked(now) }
        release()
        screen = Screen.Off
    }

    /**
     * The lock that follows may come too late to be told (R-LINK-17). A scanner stays: the question whether
     * it may use the camera also takes the application off the front.
     */
    fun leaving() {
        if (!isLive) return
        vaultLocked()
        screen = Screen.Ended(LeftTheApp)
    }

    private fun connect(qr: LinkQr, qrText: String) {
        desktop = qr.name
        sas = ""
        sent = 0
        unanswered = false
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
            // Each follows from something the owner did: a scan, and the code typed at the computer.
            is PhoneLink.Output.ShowCode, is PhoneLink.Output.ConfirmSas -> onUse()
            else -> Unit
        }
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
                unanswered = true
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

    /** Not for a request this phone refuses by itself. */
    private fun asked() {
        if (!unanswered) onUse()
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
            asked()
            send(request.req, request.itemId, whole = null)
            return
        }
        fun show(whole: Whole?) {
            asked()
            approval = approvalOf(request, entry, whole)
        }
        if (!request.whole) return show(null)
        val fields = LinkCatalog.fields(item, attachments = 0)
        // The machine refuses it, with the reason; the owner is not asked for what can't be done.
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

    /** Reads what is sent now, as bytes. An entry that is gone, or has lost its password, is a denial. */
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
        // Sent by an older version, which would send the same name again: scanning again does not help.
        LinkQr.Fault.BadName ->
            "That computer's name can't be shown safely. Update PassManager on the computer or rename the " +
                "computer, then scan its new code."
        LinkQr.Fault.NoAddress, LinkQr.Fault.NotPrivateAddress, LinkQr.Fault.BadPort,
        LinkQr.Fault.BadKey -> "That code is damaged. Scan the one your computer is showing now."
    }

    /** Null when the owner ended it here, by disconnecting or locking: the screen is put away already. */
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

        fun forApplication(
            context: Context,
            scope: CoroutineScope,
            vault: () -> List<VaultItem>,
            countAttachments: (VaultItem, (Int) -> Unit) -> Unit,
            onUse: () -> Unit,
        ): PairingModel {
            val network = LinkNetwork(context.applicationContext)
            return PairingModel(
                vault = vault,
                dialer = { qr -> { network.dial(qr.ips, qr.port) } },
                scope = scope,
                deviceName = deviceName(context),
                countAttachments = countAttachments,
                onUse = onUse,
            )
        }

        /** The name given in "About phone", or the model. */
        private fun deviceName(context: Context): String =
            android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
                ?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
    }
}
