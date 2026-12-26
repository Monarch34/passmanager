package com.passmanager.pairing

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Debug builds only: a desktop's QR text over adb instead of through the camera. Everything after the
 * camera runs as for a scan. In base64url, so that no shell strips its quotes:
 *
 *   adb shell am broadcast -n com.passmanager.dev/com.passmanager.pairing.AdbQrReceiver --es qr64 <base64url>
 *
 * Release and bench builds have an AdbQr that takes nothing, and no receiver.
 */
internal object AdbQr {
    private class Offer(val text: String, val taken: CompletableDeferred<Boolean>)

    private val inbox = MutableSharedFlow<Offer>(extraBufferCapacity = 1)

    /** Run by the scan screen while it is open. */
    suspend fun serve(onText: (String) -> Boolean) {
        inbox.collect { it.taken.complete(onText(it.text)) }
    }

    /** Null when no scan screen is open to take it. */
    fun offer(text: String): Deferred<Boolean>? {
        if (inbox.subscriptionCount.value == 0) return null
        val offer = Offer(text, CompletableDeferred())
        return if (inbox.tryEmit(offer)) offer.taken else null
    }
}

/** Answers [Taken] or [Refused] by the scan screen, or [NotTaken]: no text, or no scan screen that answered. */
internal class AdbQrReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = intent.getStringExtra(TextExtra)?.let(::decodeOrNull)
        val answer = text?.let(AdbQr::offer)
        if (answer == null) {
            resultCode = NotTaken
            return
        }
        val pending = goAsync()
        scope.launch {
            val taken = withTimeoutOrNull(AnswerTimeoutMs) { answer.await() }
            pending.resultCode = when (taken) {
                true -> Taken
                false -> Refused
                null -> NotTaken
            }
            pending.finish()
        }
    }

    private fun decodeOrNull(base64: String): String? = try {
        Base64.decode(base64, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING).decodeToString()
    } catch (refused: IllegalArgumentException) {
        null
    }

    private companion object {
        const val TextExtra = "qr64"
        const val Taken = 1
        const val Refused = 2
        const val NotTaken = 0
        const val AnswerTimeoutMs = 5_000L
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
