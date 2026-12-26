package com.passmanager.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.passmanager.crypto.hash.Sha256Length

/**
 * The end of [SecureClipboard]'s backstop alarm: takes a copied secret back when the
 * process that copied it may no longer exist.
 *
 * Declared in the manifest, because that is what lets the system start a dead process, or
 * wake a frozen one, to deliver the alarm; a receiver registered at run time dies with the
 * process it was meant to outlive. It is not exported, so the only thing that can reach it
 * is the PendingIntent this application built — and the worst that PendingIntent can be
 * made to do is empty the clipboard.
 *
 * It knows nothing about the copy except the digest the alarm carried. That is the reason
 * the digest travels in the intent at all, and the reason it is a digest: the alternative
 * that would let a new process recognise the secret is writing something derived from it to
 * disk, and thirty seconds of clipboard hygiene is not worth a file.
 *
 * Everything else is [PendingClear]'s: the same step the in-process timer takes, including
 * the rule that a clipboard this application is not allowed to look at is cleared anyway.
 * When this runs the application is usually not in front, so from Android 10 that rule is
 * the one that applies.
 */
class ClipboardClearReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Anything else is not an alarm this application set. Nothing is reported, because
        // there is nobody to report it to and nothing here logs.
        val digest = intent.getByteArrayExtra(Digest)?.takeIf { it.size == Sha256Length } ?: return
        PendingClear.fire(context.applicationContext, digest)
    }

    internal companion object {
        const val Digest = "com.passmanager.extra.CLIPBOARD_DIGEST"
    }
}
