package com.passmanager.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.os.SystemClock
import com.passmanager.crypto.hash.sha256
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Copies a value to the clipboard and, when it is a secret, takes it back after a while.
 *
 * The clipboard is shared with every other application on the device: whichever one has
 * focus can read it, and the keyboard can at any time. A page in Chrome can be filled without it
 * (`autofill/`). For everything else this is damage control, in three parts.
 *
 * ### The label says nothing
 *
 * A clip's description travels with it and is readable by the same applications as its text.
 * It used to carry the field's name, which told a reader what it was holding before it had
 * looked: "Password", "Security code". It is now [Label] for everything, which is the word
 * Chrome puts on ordinary copied text, and names neither the field nor this application.
 *
 * ### The system is told which copies are secrets
 *
 * `EXTRA_IS_SENSITIVE` keeps a value out of the preview Android 13 shows after a copy. The
 * constant arrived with API 33 but what it names is a documented string, and the platform's
 * guidance is to set that string whatever the version, so [IsSensitive] is set on all of
 * them. Before 13 the platform ignores it, and a manufacturer's build may not.
 *
 * ### A secret is taken back
 *
 * Android 13 empties the clipboard by itself after about an hour and 10 to 12 never do, so
 * a copied password would otherwise sit there until something replaced it. After
 * [clearAfterMillis] it is cleared — if it is still ours, because wiping something the user
 * copied in the meantime would be a second surprise on top of the first. "Ours" is decided
 * by a SHA-256 of what was copied and not by keeping the text: taking a secret back should
 * not mean holding another copy of it for half a minute.
 *
 * That check needs the platform's leave to look, and from Android 10 an application without
 * focus does not have it — which is exactly where this one is after the usual copy, switch
 * to the browser, paste. Then nobody can say whose clip it is, and it is **cleared anyway**.
 * [ClipboardOwnership] has the reasoning. A listener for clipboard changes is no way round
 * it: the platform withholds those callbacks from an application without focus too.
 *
 * ### Two timers, because the usual next step is to leave
 *
 * Leaving locks the vault and must not clear the clipboard, since pasting is what the user
 * left to do. So the timer has to outlive the screen, and a coroutine alone does not: a
 * process with nothing on show is frozen or killed whenever the system likes. The coroutine
 * gives the exact interval for as long as the process runs; an alarm delivered to
 * [ClipboardClearReceiver] is the backstop that does not need the process to have survived.
 * Whichever runs first stands the other down. The alarm is inexact on purpose — an exact one
 * needs a permission the user has to grant by hand, which a few seconds do not justify — so
 * the backstop can be late: the platform batches it, and holds it back while the device
 * dozes.
 *
 * ### What is left
 *
 * A copy somebody else has already taken is out of reach: a keyboard's clipboard history, a
 * manufacturer's clipboard panel, an application that had focus during the interval. A user
 * who force-stops this application removes the alarm with it. And for as long as a clear is
 * pending, the digest exists in this process and, inside the alarm, in the system server.
 * It is unsalted, so for a weak password it is as good as the password to anyone who can run
 * guesses against it — but both of those places can read the clipboard itself for the whole
 * of that time, and neither is a disk.
 */
class SecureClipboard(
    context: Context,
    private val scope: CoroutineScope,
    /**
     * How long a sensitive copy is left on the clipboard.
     *
     * Read by the screens as well as by the timers: the sentence that tells the owner a
     * password was copied says when it goes, and a sentence that names a different number
     * from the one the alarm was set for is worse than no sentence.
     */
    val clearAfterMillis: Long = DefaultClearAfterMillis,
) {
    /** The application's, because a pending clear outlives whichever screen asked for it. */
    private val context = context.applicationContext

    /** The same interval in whole seconds, which is how a sentence says it. */
    val clearAfterSeconds: Int get() = (clearAfterMillis / 1000L).toInt()

    init {
        // Zero would empty the clipboard in the instant it was filled, and on the desktop
        // zero means "never", which is not on offer here: a way to leave passwords on the
        // clipboard for good is a setting this application is better off without.
        require(clearAfterMillis > 0) { "the interval before a clear must be positive" }
    }

    /**
     * Puts [value] on the clipboard. Only a [sensitive] one is marked and later taken back:
     * a username is the user's to keep, and clearing it would only teach them that copying
     * from here is unreliable.
     */
    fun copy(value: String, sensitive: Boolean) {
        // First, and for either kind of copy. Whatever secret was waiting to be cleared is
        // about to stop being on the clipboard, and a clear that outlived it could only ever
        // hit its replacement: a username wiped in another application, where this one
        // cannot look, because a password happened to be copied before it.
        PendingClear.disarm(context)

        val clip = ClipData.newPlainText(Label, value)
        if (sensitive) {
            clip.description.extras = PersistableBundle().apply { putBoolean(IsSensitive, true) }
        }
        clipboard(context).setPrimaryClip(clip)

        if (sensitive) PendingClear.arm(context, scope, digestOf(value), clearAfterMillis)
    }

    /**
     * Takes a sensitive copy back if, as far as the platform lets us see, it is still ours.
     *
     * For something the user does on purpose — the Lock button — and for nothing else. In
     * particular not for the view model's `lock`, which also runs when the application is
     * left: that would empty the clipboard on the way to the browser. A tap means this
     * application has focus, so here the check is exact and nobody else's clip is touched.
     *
     * Does nothing when no clear is pending, and that includes a process restarted since the
     * copy: the digest was never written anywhere a new process could find it. The alarm
     * still holds it and still fires.
     */
    fun clearIfStillOurs() {
        PendingClear.fireNow(context)
    }

    companion object {
        const val DefaultClearAfterMillis: Long = 30_000L
    }
}

/**
 * Whether a clear that has come due should go ahead, given what the platform let us see.
 *
 * On its own and free of Android so that the one decision here with a trade-off in it can
 * be tested on the build machine.
 */
internal object ClipboardOwnership {

    /**
     * Readable and ours is cleared. Readable and anything else is left alone: the user has
     * copied over the secret themselves, and what is there now belongs to them.
     *
     * Not readable is **cleared**, without knowing. The two ways of being wrong are not
     * equal. Clearing wrongly costs something the user copied in the last thirty seconds,
     * which they can copy again. Leaving wrongly costs a password on the clipboard until
     * something replaces it — indefinitely on Android 10 to 12, which never expire it — for
     * every application that gains focus in that time to read. And not readable is the
     * common case, not an edge: it is what the platform answers whenever this application
     * is not the one in front, which is where copying a password is meant to lead.
     *
     * @param readable whether the platform let this application look at the clipboard.
     * @param currentDigest SHA-256 of the text there now, or null if nothing there could be
     *   ours: it is empty, or not text, or does not carry our label.
     * @param ours SHA-256 of the secret that was copied.
     */
    fun shouldClear(readable: Boolean, currentDigest: ByteArray?, ours: ByteArray): Boolean =
        // Constant-time, as every comparison of something derived from a secret is here.
        !readable || (currentDigest != null && MessageDigest.isEqual(currentDigest, ours))
}

/**
 * The one clear that may be pending, and both of the timers behind it.
 *
 * Process-wide rather than a member of [SecureClipboard], for two reasons. There is one
 * system clipboard, so there is at most one secret to take back, however many view models
 * have come and gone. And [ClipboardClearReceiver] is created by the system and handed
 * nothing: a static is the only way it can find the coroutine it has to stand down.
 *
 * Nothing here survives the process, deliberately. A process started just to receive the
 * alarm finds [armed] empty and works from the digest the alarm carried.
 */
internal object PendingClear {
    private var armed: ByteArray? = null
    private var timer: Job? = null

    @Synchronized
    fun arm(context: Context, scope: CoroutineScope, digest: ByteArray, afterMillis: Long) {
        armed = digest

        // The alarm before the coroutine. On an immediate dispatcher `launch` runs the body
        // on the spot, and if the delay ever failed to suspend, `fire` would stand down an
        // alarm that did not exist yet and the one set afterwards would answer to nobody.
        //
        // ELAPSED_REALTIME without _WAKEUP: a sleeping device is not woken for this, and the
        // alarm goes off when it next wakes. `set` and never `setExact`, which needs
        // SCHEDULE_EXACT_ALARM. The digest rides in the intent because the alarm may be all
        // that is left of this process, and FLAG_IMMUTABLE keeps whoever handles the
        // PendingIntent on the way from putting a different one in.
        val alarm = PendingIntent.getBroadcast(
            context,
            0,
            receiver(context).putExtra(ClipboardClearReceiver.Digest, digest),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms(context).set(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + afterMillis,
            alarm,
        )

        timer = scope.launch {
            delay(afterMillis)
            fire(context, digest)
        }
    }

    @Synchronized
    fun disarm(context: Context) {
        // When the coroutine is what got here, this cancels the job it is running in. That
        // is harmless: nothing after this point suspends, so nothing notices.
        timer?.cancel()
        timer = null
        armed = null
        // The PendingIntent is cancelled as well as the alarm, so that the system server
        // lets go of the digest now rather than whenever it next tidies up.
        val alarm = PendingIntent.getBroadcast(
            context,
            0,
            receiver(context),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarms(context).cancel(alarm)
        alarm.cancel()
    }

    /** Where both timers end. [digest] is the one the caller was armed with. */
    @Synchronized
    fun fire(context: Context, digest: ByteArray) {
        // A broadcast that was already on its way when a newer copy replaced the one it was
        // for. That copy has a clear of its own coming, and this must not stand it down.
        val current = armed
        if (current != null && !MessageDigest.isEqual(current, digest)) return

        disarm(context)
        takeBack(context, digest)
    }

    @Synchronized
    fun fireNow(context: Context) {
        fire(context, armed ?: return)
    }

    private fun takeBack(context: Context, ours: ByteArray) {
        val clipboard = clipboard(context)
        val seen = look(clipboard)
        if (!ClipboardOwnership.shouldClear(seen.readable, seen.digest, ours)) return
        // Writing needs no focus, so this works from the background. It is guarded because
        // it may be running in a broadcast receiver, where an exception out of some
        // manufacturer's clipboard service would be a crash dialog over another application.
        runCatching {
            clipboard.clearPrimaryClip()
        }
    }

    private class Seen(val readable: Boolean, val digest: ByteArray?)

    private fun look(clipboard: ClipboardManager): Seen {
        // A null answer means "empty" or "you do not have focus, so you may not look", and
        // nothing tells the two apart, so an unanswered look is never "readable".
        val unanswered = Seen(readable = false, digest = null)

        // The description before the text, because looking at it is free and reading the
        // text is not: from Android 12 the user is told when an application reads a clip
        // another one put there, and rightly. A clip without our label is not ours, and is
        // never read. One that happens to share it is read, hashed and left where it is.
        val description = runCatching { clipboard.primaryClipDescription }.getOrNull()
            ?: return unanswered
        if (description.label?.toString() != Label) return Seen(readable = true, digest = null)

        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return unanswered
        val text = clip.takeIf { it.itemCount == 1 }?.getItemAt(0)?.text
        return Seen(readable = true, digest = text?.let { digestOf(it.toString()) })
    }

    private fun receiver(context: Context) = Intent(context, ClipboardClearReceiver::class.java)

    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)
}

/** Neutral on purpose, and also how a clip is first recognised as possibly ours. */
private const val Label = "text"

/** The value of `ClipDescription.EXTRA_IS_SENSITIVE`. The constant itself needs API 33. */
private const val IsSensitive = "android.content.extra.IS_SENSITIVE"

private fun clipboard(context: Context) = context.getSystemService(ClipboardManager::class.java)

/** SHA-256 of the text as UTF-8. The bytes made for hashing are wiped; the digest is kept. */
private fun digestOf(text: String): ByteArray {
    val utf8 = text.encodeToByteArray()
    try {
        return sha256(utf8)
    } finally {
        utf8.fill(0)
    }
}
