package com.passmanager.autofill

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.site.isSameSite
import com.passmanager.session.VaultAccess
import com.passmanager.ui.components.BrandMark
import com.passmanager.vault.VaultSession

/**
 * Where a password typed into a page goes: into a login of exactly its site, after a yes, or into
 * a new one ([account]). Android asks to save it also when the site has refused it, so no saved
 * login changes without that yes (R-AUTOFILL-10). [onDone] hears the sentence to leave with.
 */
class SaveModel(
    private val access: VaultAccess,
    private val typed: Typed,
    siteName: (String) -> String?,
    /** The logos these entries wear. It reads a file, so it is asked on the worker. */
    private val marksOf: (List<VaultItem>) -> Map<ItemId, BrandMark>,
    private val onDone: (said: String) -> Unit,
) {
    private val session: VaultSession? get() = access.sessions.session
    private val failure = access.failure

    /** The username that was typed; empty when the page gave none. */
    val username: String get() = typed.username

    /** This site's logins that a yes can change, the likely one first. */
    var matches by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    /** The login that would be changed, until the owner answers [refuse], or [confirm] has ended. */
    var asking by mutableStateOf<VaultItem?>(null)
        private set

    /** Whether [asking] had a yes already that wrote nothing, because the login had changed by then. */
    var askedAgain by mutableStateOf(false)
        private set

    private var marks by mutableStateOf<Map<ItemId, BrandMark>>(emptyMap())

    /**
     * True while a change is on its way to disk, and while the list is read again where none was made:
     * a tap must neither begin another nor raise a question that the reading then swaps.
     */
    var saving by mutableStateOf(false)
        private set

    /** A login made of what was typed. Its form has no fields: the page is filled with nothing. */
    val account = NewAccountModel(
        access,
        LoginForm(typed.host, username = null, passwords = emptyList(), LoginForm.Kind.SignIn),
        siteName,
        typed,
        onSaved = { onDone(Saved) },
    )

    val failureMessage: String? get() = failure.message

    init {
        access.sessions.onLocked {
            matches = emptyList()
            asking = null
            marks = emptyMap()
        }
    }

    fun markOf(login: VaultItem): BrandMark? = marks[login.id]

    /** Whether [login] has the typed password already, so that its username is what would change. */
    fun renames(login: VaultItem): Boolean = login.password == typed.password

    /**
     * Reads the open vault for what is shown first. [then] runs once that is in place, and not at
     * all when there is nothing to show: it is saved already, or the vault was locked meanwhile.
     */
    fun load(then: () -> Unit = {}) = list {
        then()
        // Last, since nothing waits for them.
        val own = matches
        access.read(failed = null, work = { marksOf(own) }) { marks = it }
    }

    /** [asked] is the login of a yes that came too late. */
    private fun list(asked: ItemId? = null, then: () -> Unit) {
        val open = session ?: return
        val answered = asking
        access.read(
            failed = NotSaved.takeIf { asked != null },
            work = { open.items.filter { isSameSite(it.address, typed.host) }.logins().sortedBy(::likeness) },
            settled = ::ended,
        ) { own ->
            // One that has it all has nothing to get. It is only here when it does not count as saved.
            matches = own.filterNot(::hasAll)
            when {
                isSaved(own) || own.any { it.id == asked && hasAll(it) } -> onDone("Already saved in PassManager.")
                own.isEmpty() -> {
                    // There is no list to show: an answered question stays until the new login takes its place.
                    asking = answered
                    saving = answered != null
                    account.start(then, settled = ::ended)
                }
                else -> {
                    asking = surelyMeant(own)
                    then()
                }
            }
        }
    }

    fun choose(item: VaultItem) {
        if (saving) return
        // The last tap counts: no new login comes up in front of the question.
        account.cancel()
        askedAgain = false
        asking = item
    }

    /** A new login in place of a saved one. */
    fun startNew() {
        if (!saving) account.start()
    }

    fun refuse() {
        asking = null
    }

    /** The owner's yes: [asking] gets the typed password or, where it has that one, the typed username. */
    fun confirm() {
        val asked = asking ?: return
        val open = session ?: return
        if (saving) return
        saving = true
        val now = System.currentTimeMillis()
        access.change(NotSaved, work = { open.change(asked, now) }, settled = ::ended, wrote = { it }) { changed ->
            if (changed) {
                onDone(Saved)
            } else {
                // Set back before anything is drawn: the question stays until its login is read again.
                saving = true
                asking = asked
                list(asked.id) {
                    asking = matches.firstOrNull { it.id == asked.id }
                    askedAgain = asking != null
                    if (asking == null) failure.say("That login is no longer in the vault.")
                }
            }
        }
    }

    /** Nothing is under way any more, and the question that began it goes, a failure's too. */
    private fun ended() {
        saving = false
        asking = null
    }

    /**
     * Changes [asked] as it is on the disk by now, and says whether it did: the yes was for the
     * username and the password it had, and the application may have changed them since. One that has
     * all that was typed would only lose its username. Left by an exception, as [saveUnlessTaken] is, so
     * that nothing is written then.
     */
    private fun VaultSession.change(asked: VaultItem, now: Long): Boolean = try {
        save { entries ->
            val entry = entries.firstOrNull { it.id == asked.id && isSameSite(it.address, typed.host) }
            if (entry == null || entry.username != asked.username || entry.password != asked.password) throw Outdated()
            if (hasAll(entry)) throw Outdated()
            listOf(if (renames(entry)) entry.withUsername(typed.username, now) else entry.withPassword(typed.password, now))
        }
        true
    } catch (_: Outdated) {
        false
    }

    fun dismissFailure() = failure.clear()

    /** What speaks for a login being the one that was typed, the strongest first. */
    private enum class Likeness { Username, OldPassword, Password, None }

    private fun likeness(login: VaultItem): Likeness = when {
        hasTypedUsername(login) -> Likeness.Username
        hasOldPassword(login) -> Likeness.OldPassword
        login.password == typed.password -> Likeness.Password
        else -> Likeness.None
    }

    // An empty username and an empty old password were not typed, so they match nothing.
    private fun hasTypedUsername(login: VaultItem): Boolean =
        typed.username.isNotEmpty() && login.username.equals(typed.username, ignoreCase = true)

    private fun hasOldPassword(login: VaultItem): Boolean = !typed.old.isEmpty && login.password == typed.old

    /** Whether [login] has the typed password, and the typed username if there was one. */
    private fun hasAll(login: VaultItem): Boolean =
        renames(login) && (typed.username.isEmpty() || hasTypedUsername(login))

    /**
     * The one of [own] to ask about at once, if there is one: the wrong one would lose its password. So
     * not where two are equally likely, nor where the username is one login's and the old password another's.
     */
    private fun surelyMeant(own: List<VaultItem>): VaultItem? {
        val old = own.filter(::hasOldPassword)
        val named = own.filter(::hasTypedUsername).ifEmpty { return old.singleOrNull() }
        return named.singleOrNull()?.takeIf { old.isEmpty() || it in old }
    }

    /**
     * Whether one of [own] is what was typed. Without a username any with the password is, unless
     * another still has the old one: that is the account whose password was changed.
     */
    private fun isSaved(own: List<VaultItem>): Boolean =
        own.any(::hasAll) && (typed.username.isNotEmpty() || own.none { !hasAll(it) && hasOldPassword(it) })
}

private class Outdated : Exception()

/** Only of a login, which everything listed here is. */
private val VaultItem.password: SecretText get() = (payload as ItemPayload.Login).password

private fun VaultItem.withUsername(username: String, now: Long): VaultItem =
    edited((payload as ItemPayload.Login).copy(username = username), now)

private const val Saved = "Saved in PassManager."
