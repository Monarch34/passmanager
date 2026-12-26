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
import com.passmanager.session.Refusal
import com.passmanager.session.VaultAccess
import com.passmanager.session.byTitle
import com.passmanager.ui.components.BrandMark
import com.passmanager.ui.components.CopyTarget
import com.passmanager.vault.Attachment
import com.passmanager.vault.VaultSession
import kotlinx.coroutines.Job

class ItemsModel(
    private val access: VaultAccess,
    resolver: ContentResolver,
    secureClipboard: SecureClipboard,
    /** Read on the worker. */
    brandBundle: () -> String,
) {
    private val sessions = access.sessions
    private val failure = access.failure
    private val session: VaultSession? get() = sessions.session

    private val files = AttachmentsModel(resolver)

    /** The timer that takes a secret back outlives the screen that copied it. */
    val clipboard = CopyTarget(secureClipboard.clearAfterSeconds) { value, sensitive ->
        secureClipboard.copy(value, sensitive = sensitive)
    }

    /** By title, in the alphabet of the phone's language (R-FLOW-15). */
    var items by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    /** Found after [items], and empty while locked (R-ICON-08). */
    val brands = BrandMarks(brandBundle)

    val search = ItemsSearch(access) { items }

    internal val editors = OpenEditors()

    private var matching: Job? = null
    private var naming: Job? = null
    private var banking: Job? = null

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

    fun commonUsernames(): List<String> = items.commonUsernames(OfferedUsernames)

    /** [then] gets an empty name when the site is not known. The last address asked for wins. */
    fun nameSite(address: String, then: (String) -> Unit) {
        naming?.cancel()
        naming = access.read(failed = null, work = { brands.siteName(address) }) { then(it.orEmpty()) }
    }

    /** [then] gets null when [title] names no known bank. The last title asked for wins. */
    fun bankNamed(title: String, then: (BrandMark?) -> Unit) {
        banking?.cancel()
        banking = access.read(failed = null, work = { brands.bankNamed(title) }, done = then)
    }

    /** Goes up when a backup may have brought attachments, so that whoever shows an entry's reads them again. */
    var restores by mutableIntStateOf(0)
        private set

    fun restored() {
        restores++
        reload()
    }

    /** [then] runs once the entries are in place, and not at all if the vault was locked meanwhile. */
    fun reload(then: () -> Unit = {}) {
        val open = session ?: return
        access.read(failed = null, work = { open.items.byTitle() }, inTurn = true) {
            present(it)
            then()
        }
    }

    /** Shows what the fill screen saved beside this window. */
    fun refresh() {
        val open = session ?: return
        // Compared with the list, not asked of `refresh`: another change may have read the file before it.
        val read = {
            open.refresh()
            open.items.byTitle().takeIf { it != items }
        }
        access.read(failed = null, work = read, inTurn = true) { if (it != null) present(it) }
    }

    /** [entries] are already in order. */
    private fun present(entries: List<VaultItem>) {
        items = entries
        search.again()
        matching?.cancel()
        // Of an empty vault too: its first card is drawn with its network's mark while it is typed.
        matching = access.read(failed = null, work = { brands.match(entries) }, done = brands::show)
    }

    fun item(id: String): VaultItem? = items.firstOrNull { it.id.value == id }

    /** One deleted while its editor is open stays there, and Save brings it back (R-FLOW-42). */
    fun toEdit(id: String): VaultItem? = item(id) ?: editors.edited(id)

    fun dismissFailure() {
        failure.clear()
    }

    fun pickerOpened() = access.pickerOpened()

    fun pickerClosed() = access.pickerClosed()

    fun save(item: VaultItem) = write(NotSaved, onDone = {}) { it.save(item) }

    /**
     * [forBank] is the bank a new card was written from (R-BANK-04); [picked] are the cards a bank's own form was
     * given (R-BANK-08). [from] is the entry as the editor knows it: one that changed since is not written over
     * (R-FLOW-42). [onSaved] runs only once the entry is on disk (R-FLOW-07).
     *
     * In this order (R-ATTACH-06): the entry, because a file is sealed onto one that exists; the removals, so
     * that a full entry never holds one file too many; the new files. A save tried again uses the same entry and
     * seals no file twice.
     */
    internal fun saveFromEditor(
        item: VaultItem,
        forBank: String?,
        draft: AttachmentDraft,
        picked: Set<ItemId> = emptySet(),
        from: VaultItem? = null,
        onSaved: () -> Unit,
    ) {
        // A second tap would close the editor twice, and the second time the screen under it too.
        if (saving) return
        saving = true
        val removing = draft.removed.toList()
        // Held from here: the editor may close before the worker reaches a file.
        val adding = draft.added.filter { it.hold() }
        // The entries go in before the files do: a file that fails leaves the cards linked.
        var written = false
        var linked = false
        val settled = {
            if (written) editors.saved(item)
            if (linked && forBank != null) editors.linkedMeanwhile(forBank, item.id)
            if (linked) picked.forEach { editors.linkedMeanwhile(item.id.value, it) }
            saving = false
            adding.forEach(PendingAttachment::release)
        }
        write(NotSaved, onSaved, onSettled = settled) { open ->
            open.eraseWithLock(listOf(item))
            var new = false
            open.save { items ->
                val kept = items.firstOrNull { it.id == item.id }
                if (from != null && kept != null && kept.payload != from.payload) throw Refusal(ChangedMeanwhile)
                // On a retry after a file failed, the new card is linked already, and may be with another bank since.
                new = kept == null
                // Deleted meanwhile: older than its deletion, the next restore would delete it again.
                val entry = if (new && from != null) item.copy(updatedAt = System.currentTimeMillis()) else item
                val entries = items.filter { it.id != item.id } + entry
                listOf(entry) + when {
                    forBank == null -> entries.givenTo(item.id.value, picked)
                    new -> entries.givenTo(forBank, setOf(item.id))
                    else -> emptyList()
                }
            }
            written = true
            linked = forBank == null || new
            removing.forEach(open::deleteAttachment)
            // The files of an earlier try went with the entry that was deleted.
            if (new) adding.forEach { it.sealedAs = null }
            adding.filter { it.sealedAs == null }.forEach { files.seal(open, item.id, it) }
        }
    }

    /**
     * Takes [card] from whichever bank had it (R-BANK-06, R-BANK-07). [saving] stops an editor open under this
     * screen meanwhile: it still holds the old links.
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

    /** Reads the header of every attachment in the vault. */
    fun attachments(item: VaultItem, show: (List<Attachment>) -> Unit) {
        val open = session ?: return
        access.read("This entry's attachments couldn't be read.", work = { open.attachments(item.id) }, done = show)
    }

    /** Takes no turn: a provider may be slow to hand the file over, and no other change should wait for that. */
    fun attach(item: VaultItem, uri: Uri, onDone: () -> Unit = {}) {
        val open = session ?: return
        access.write(NotAttached, work = { files.attach(open, item.id, uri) }) { reload(onDone) }
    }

    /** A file too large is refused now (R-ATTACH-01). One that arrives after a lock is discarded with its editor. */
    internal fun readPicked(uri: Uri, draft: AttachmentDraft) {
        if (session == null) return
        failure.clear()
        access.read(
            "That file couldn't be read.",
            work = { files.read(uri) },
            dropped = PendingAttachment::discard,
            awaited = { !draft.closed },
            done = draft::add,
        )
    }

    /** For the render harness, which has no content provider to read from. */
    internal fun attachBytes(item: VaultItem, filename: String, mimeType: String, bytes: ByteArray) {
        files.attachBytes(checkNotNull(session) { "the vault is locked" }, item.id, filename, mimeType, bytes)
    }

    /** The decrypted bytes, for sharing or saving. The caller must destroy the result. */
    fun openAttachment(id: String): Secret? = session?.openAttachment(id)

    /** Destroys the decrypted bytes. Never on the main thread. */
    internal fun preview(attachment: Attachment) = previewOf(attachment, openAttachment(attachment.id))

    /** Never on the main thread. */
    internal fun preview(file: PendingAttachment) = files.preview(file)

    fun deleteAttachment(id: String, onDone: () -> Unit = {}) =
        write("The attachment couldn't be removed. Try again.", onDone) { it.deleteAttachment(id) }

    /**
     * [onDone] runs only when the change was made. One that failed may have written a part, so the list is then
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

private const val NotSaved = "This entry couldn't be saved. Check that the phone has free storage, then try again."
private const val ChangedMeanwhile =
    "This entry was changed while you were editing it, so nothing was saved. " +
        "Copy what you typed, close this page, then open the entry again."
private const val NotAttached = "The file couldn't be attached. Check that the phone has free storage, then try again."

private const val OfferedUsernames = 3
