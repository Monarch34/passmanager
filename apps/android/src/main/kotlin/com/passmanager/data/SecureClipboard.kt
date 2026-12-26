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
 * Copies a value to the clipboard and takes a secret back after [clearAfterMillis], unless something else
 * is seen there by then ([ClipboardOwnership]). What was copied is recognised by its SHA-256, so that no
 * second copy of the text is kept.
 *
 * There are two timers, because the owner usually leaves to paste and the process may then be frozen or
 * killed: a coroutine for the exact interval, and an inexact alarm ([ClipboardClearReceiver]) that does not
 * need the process.
 */
class SecureClipboard(
    context: Context,
    private val scope: CoroutineScope,
    val clearAfterMillis: Long = DefaultClearAfterMillis,
) {
    /** The application's, because a pending clear outlives whichever screen asked for it. */
    private val context = context.applicationContext

    val clearAfterSeconds: Int get() = (clearAfterMillis / 1000L).toInt()

    init {
        require(clearAfterMillis > 0) { "the interval before a clear must be positive" }
    }

    /** Only a [sensitive] value is marked and later taken back. */
    fun copy(value: String, sensitive: Boolean) {
        // For either kind of copy: the clear of the secret before it could otherwise hit this one.
        PendingClear.disarm(context)

        val clip = ClipData.newPlainText(Label, value)
        if (sensitive) {
            clip.description.extras = PersistableBundle().apply { putBoolean(IsSensitive, true) }
        }
        clipboard(context).setPrimaryClip(clip)

        if (sensitive) PendingClear.arm(context, scope, digestOf(value), clearAfterMillis)
    }

    /**
     * For the Lock button only: a tap means this application has focus, so the check is exact. A lock on
     * leaving must not do this, or it would empty the clipboard on the way to paste. In a process started
     * since the copy it does nothing, and the alarm still fires.
     */
    fun clearIfStillOurs() {
        PendingClear.fireNow(context)
    }

    companion object {
        const val DefaultClearAfterMillis: Long = 30_000L
    }
}

internal object ClipboardOwnership {

    /**
     * A clipboard this application may not look at is cleared too. That is the usual case, since the owner
     * has left to paste, and clearing wrongly costs a copy while leaving wrongly leaves a password there.
     * [currentDigest] is null when nothing there could be ours.
     */
    fun shouldClear(readable: Boolean, currentDigest: ByteArray?, ours: ByteArray): Boolean =
        // In constant time.
        !readable || (currentDigest != null && MessageDigest.isEqual(currentDigest, ours))
}

/**
 * The one clear that may be pending, and both its timers. Process-wide: there is one clipboard, and the
 * system creates [ClipboardClearReceiver] with nothing handed to it. A process started for the alarm
 * finds [armed] null.
 */
internal object PendingClear {
    private var armed: ByteArray? = null
    private var timer: Job? = null

    @Synchronized
    fun arm(context: Context, scope: CoroutineScope, digest: ByteArray, afterMillis: Long) {
        armed = digest

        // The alarm before the coroutine: if `fire` ran at once, an alarm set after it would be left over.
        // Without _WAKEUP, a sleeping device is not woken; `setExact` would need a permission.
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
        // May cancel the job this runs in, which is harmless: nothing below suspends.
        timer?.cancel()
        timer = null
        armed = null
        // The PendingIntent too, so that the system server lets go of the digest now.
        val alarm = PendingIntent.getBroadcast(
            context,
            0,
            receiver(context),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarms(context).cancel(alarm)
        alarm.cancel()
    }

    @Synchronized
    fun fire(context: Context, digest: ByteArray) {
        // A late broadcast for an older copy: the newer one has a clear of its own coming.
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
        // Guarded: in a receiver, an exception from a maker's clipboard service would be a crash dialog
        // over another application.
        runCatching {
            clipboard.clearPrimaryClip()
        }
    }

    private class Seen(val readable: Boolean, val digest: ByteArray?)

    private fun look(clipboard: ClipboardManager): Seen {
        // Null means "empty" or "you may not look", and nothing tells the two apart.
        val unanswered = Seen(readable = false, digest = null)

        // The description first: Android 12 tells the user when an application reads another's text, so
        // a clip without our label is never read.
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

/** Neutral, because other applications can read it. Also how a clip is first recognised as possibly ours. */
private const val Label = "text"

/** The value of `ClipDescription.EXTRA_IS_SENSITIVE`. The constant itself needs API 33. */
private const val IsSensitive = "android.content.extra.IS_SENSITIVE"

private fun clipboard(context: Context) = context.getSystemService(ClipboardManager::class.java)

private fun digestOf(text: String): ByteArray {
    val utf8 = text.encodeToByteArray()
    try {
        return sha256(utf8)
    } finally {
        utf8.fill(0)
    }
}
