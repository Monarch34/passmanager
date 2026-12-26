package com.passmanager.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.passmanager.crypto.hash.Sha256Length

/**
 * Where [SecureClipboard]'s alarm lands. In the manifest, so that the system can start a dead process for
 * it. It knows the copy only by the digest the alarm carried.
 */
class ClipboardClearReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Anything else is not an alarm this application set.
        val digest = intent.getByteArrayExtra(Digest)?.takeIf { it.size == Sha256Length } ?: return
        PendingClear.fire(context.applicationContext, digest)
    }

    internal companion object {
        const val Digest = "com.passmanager.extra.CLIPBOARD_DIGEST"
    }
}
