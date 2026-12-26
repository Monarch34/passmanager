package com.passmanager.items

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.crypto.Secret
import com.passmanager.data.SecureClipboard
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.item.commonUsernames
import com.passmanager.items.attachments.AttachmentDraft
import com.passmanager.items.attachments.AttachmentsModel
import com.passmanager.items.attachments.PendingAttachment
import com.passmanager.items.attachments.previewOf
import com.passmanager.session.VaultAccess
import com.passmanager.session.byTitle
import com.passmanager.ui.components.BrandMark
import com.passmanager.ui.components.CopyTarget
import com.passmanager.vault.Attachment
import com.passmanager.vault.VaultSession
import kotlinx.coroutines.Job

/**
 * The entries of the open vault: the list, saving and deleting one, and the files attached to them
 * (ADR-0005 M5). What narrows the list is [search]'s; what is typed and not yet saved, [editors]'.
 */
class ItemsModel(
    private val access: VaultAccess,
    resolver: ContentResolver,
    secureClipboard: SecureClipboard,
    /** The logo bundle the application ships, as text; read on the worker. */
    brandBundle: () -> String,
) {
    private val sessions = access.sessions
    private val failure = access.failure
    private val session: VaultSession? get() = sessions.session

    private val files = AttachmentsModel(resolver)

    /** Where a copy goes; the timer that takes a secret back outlives the screen that copied it. */
    val clipboard = CopyTarget(secureClipboard.clearAfterSeconds) { value, sensitive ->
        secureClipboard.copy(value, sensitive = sensitive)
    }

    /** By title, in the alphabet of the phone's language (R-FLOW-15). */
    var items by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    /** The logos [items] wear, found after them; empty while locked (R-ICON-08). */
    val brands = BrandMarks(brandBundle)

    val search = ItemsSearch(access) { items }

    internal val editors = OpenEditors()

    private var matching: Job? = null
    private var naming: Job? = null
    private var banking: Job? = null

    /** True while an editor's save is on its way to disk. */
    var saving by mutableStateOf(false)
        private set

    val failureMessage: String? get() = failure.message

    /** Goes up with every failure, the same sentence again included. */
    val failures: Int get() = failure.count

    init {
        sessions.onLocked {
            editors.keep(emptySet())
            matching?.cancel()
            brands.clear()
            items = emptyList()
            search.showAll()
            saving = false
        }
    }

    /** The usernames the open vault's logins use most, for a login that has none yet (R-FLOW-22). */
    fun commonUsernames(): List<String> = items.commonUsernames(OfferedUsernames)

    /** Tells [then] what the site at [address] is called, empty when it names none. The last address asked for wins. */
    fun nameSite(address: String, then: (String) -> Unit) {
        naming?.cancel()
        naming = access.read(failed = null, work = { brands.siteName(address) }) { then(it.orEmpty()) }
    }

    /** Tells [then] the bank a card named [title] is from, null when it names none. The last title asked for wins. */
    fun bankNamed(title: String, then: (BrandMark?) -> Unit) {
        banking?.cancel()
        banking = access.read(failed = null, work = { brands.bankNamed(title) }, done = then)
    }

    /** Goes up when a backup may have brought attachments, so whoever shows an entry's reads them again. */
    var restores by mutableIntStateOf(0)
        private set

    /** A backup changed the entries, or brought attachments to them. */
    fun restored() {
        restores++
        reload()
    }

    /**
     * Takes the entries from the open vault: after it opens, or after an import changed them.
     * [then] runs once they are in place, and not at all if the vault was locked meanwhile.
     */
    fun reload(then: () -> Unit = {}) {
        val open = session ?: return
        access.read(failed = null, work = { open.items.byTitle() }, inTurn = true) {
            present(it)
            then()
        }
    }

    /**
     * Shows [entries], already in order, then finds their logos. A newer list cancels the search
     * for an older one.
     */
    private fun present(entries: List<VaultItem>) {
        items = entries
        search.again()
        matching?.cancel()
        // Of an empty vault too: its first card is drawn, as it is typed, with its network's mark.
        // A bundle that cannot be read leaves every entry its letter.
        matching = access.read(failed = null, work = { brands.match(entries) }, done = brands::show)
    }

    fun item(id: String): VaultItem? = items.firstOrNull { it.id.value == id }

    fun dismissFailure() {
        failure.clear()
    }

    fun pickerOpened() = access.pickerOpened()

    fun pickerClosed() = access.pickerClosed()

    fun save(item: VaultItem) = write(NotSaved, onDone = {}) { it.save(item) }

    /**
     * Saves what the editor holds, whichever of its two buttons was pressed (R-BANK-04).
     *
     * [forBank] names the bank a new card was written from: the card belongs to it the moment
     * it exists, and asking afterwards would be asking again for something already said.
     * [picked] are the cards a bank's own form was given, and take with them (R-BANK-08).
     * [onSaved] runs only once the entry is on disk, so an editor whose save failed stays open
     * with what was typed (R-FLOW-07).
     *
     * The files the editor added and removed go with the entry, and only now (R-ATTACH-06): the
     * entry first, because a file can only be sealed onto an entry that exists; the removals
     * next, so that an entry at its limit with one file swapped for another never holds one
     * too many; the new files last. A save that fails part of the way is tried again whole,
     * with the same entry, and a file already sealed is not sealed twice.
     */
    internal fun saveFromEditor(
        item: VaultItem,
        forBank: String?,
        draft: AttachmentDraft,
        picked: Set<ItemId> = emptySet(),
        onSaved: () -> Unit,
    ) {
        // A second tap while the first save is on its way would close the editor twice, and
        // the second close would take the screen under it too.
        if (saving) return
        saving = true
        val removing = draft.removed.toList()
        // Held from here, on this thread: the editor may close before the worker reaches a
        // file, and the file must still be there when it does.
        val adding = draft.added.filter { it.hold() }
        // The entries go in before the files do: a file that fails leaves the cards linked.
        var linked = false
        val settled = {
            if (linked && forBank != null) editors.linkedMeanwhile(forBank, item.id)
            if (linked) picked.forEach { editors.linkedMeanwhile(item.id.value, it) }
            saving = false
            adding.forEach(PendingAttachment::release)
        }
        write(NotSaved, onSaved, onSettled = settled) { open ->
            var new = false
            open.save { items ->
                // Tried again after a file failed, a new card was linked already, and may be with another bank since.
                new = items.none { it.id == item.id }
                val entries = items.filter { it.id != item.id } + item
                listOf(item) + when {
                    forBank == null -> entries.givenTo(item.id.value, picked)
                    new -> entries.givenTo(forBank, setOf(item.id))
                    else -> emptyList()
                }
            }
            linked = forBank == null || new
            removing.forEach(open::deleteAttachment)
            adding.filter { it.sealedAs == null }.forEach { files.seal(open, item.id, it) }
        }
    }

    /**
     * Gives [card] to [bank], from whichever bank had it (R-BANK-06, R-BANK-07). An editor open
     * under this screen waits as it does for a save: it still holds the links there were.
     */
    fun linkCard(card: ItemId, bank: ItemId) {
        saving = true
        var linked = false
        val settled = {
            if (linked) editors.linkedMeanwhile(bank.value, card)
            saving = false
        }
        write(NotSaved, onDone = {}, onSettled = settled) { open ->
            open.save { it.givenTo(bank.value, setOf(card)) }
            linked = true
        }
    }

    fun delete(id: ItemId) {
        val now = System.currentTimeMillis()
        write("This entry couldn't be deleted. Try again.", onDone = {}) { it.delete(id, now) }
    }

    // ── Attachments ─────────────────────────────────────────────────────────

    /** Lists [item]'s attachments and hands them to [show]. Finding them reads every attachment's header. */
    fun attachments(item: VaultItem, show: (List<Attachment>) -> Unit) {
        val open = session ?: return
        access.read("This entry's attachments couldn't be read.", work = { open.attachments(item.id) }, done = show)
    }

    /**
     * Seals a picked file onto [item]; [onDone] runs once it is there. It takes no turn, since a
     * provider may be slow to hand the file over and no other change should wait for that.
     */
    fun attach(item: VaultItem, uri: Uri, onDone: () -> Unit = {}) {
        val open = session ?: return
        access.write(NotAttached, work = { files.attach(open, item.id, uri) }) { reload(onDone) }
    }

    /**
     * Reads a picked file off the drawing thread and hands it to [onRead] here, for the editor
     * to keep until Save (R-ATTACH-06). A file too large is said now (R-ATTACH-01). One that arrives
     * after the vault locked goes nowhere: the editor it was for is gone.
     */
    internal fun readPicked(uri: Uri, onRead: (PendingAttachment) -> Unit) {
        if (session == null) return
        failure.clear()
        access.read(
            "That file couldn't be read.",
            work = { files.read(uri) },
            dropped = PendingAttachment::discard,
            done = onRead,
        )
    }

    /**
     * Seals bytes already read onto an item, here and now. The render harness gives an entry
     * a real attachment this way, without a content provider to read it from.
     */
    internal fun attachBytes(item: VaultItem, filename: String, mimeType: String, bytes: ByteArray) {
        files.attachBytes(checkNotNull(session) { "the vault is locked" }, item.id, filename, mimeType, bytes)
    }

    /** The decrypted bytes, for sharing or saving. The caller must destroy the result. */
    fun openAttachment(id: String): Secret? = session?.openAttachment(id)

    /** Decrypts, decodes and destroys; call it off the thread that draws. */
    internal fun preview(attachment: Attachment) = previewOf(attachment, openAttachment(attachment.id))

    /** Decodes a file picked and not yet sealed; call it off the thread that draws. */
    internal fun preview(file: PendingAttachment) = files.preview(file)

    /** [onDone] runs once the attachment is gone. */
    fun deleteAttachment(id: String, onDone: () -> Unit = {}) =
        write("The attachment couldn't be removed. Try again.", onDone) { it.deleteAttachment(id) }

    /**
     * Runs a change to the vault and shows the list it leaves. [onDone] runs only when the change
     * was made. One that failed part of the way may have written the part before, so the list is
     * taken from the vault again (R-FLOW-27).
     */
    private fun write(
        failed: String,
        onDone: () -> Unit,
        onSettled: () -> Unit = {},
        change: (VaultSession) -> Unit,
    ) {
        val open = session ?: return onSettled()
        var made = false
        access.change(
            failed,
            work = { change(open); open.items.byTitle().also { made = true } },
            settled = {
                onSettled()
                if (!made) reload()
            },
        ) {
            present(it)
            onDone()
        }
    }
}

/**
 * What a refused write says, when it is not one of [VaultAccess]'s own. A write that
 * adds to the vault most often fails for want of room, so that is the first thing to check.
 */
private const val NotSaved = "This entry couldn't be saved. Check that the phone has free storage, then try again."
private const val NotAttached = "The file couldn't be attached. Check that the phone has free storage, then try again."

private const val OfferedUsernames = 3
