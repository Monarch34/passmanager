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
 * A desktop's QR text, handed over the USB cable instead of through the camera: debug (.dev)
 * builds only, so a test run pairs without a phone held up to the screen. The text goes where the
 * camera's does (the scan screen's onText), so only the camera is skipped; parsing, the handshake,
 * the code and the check numbers all run as they do for a scan. The text travels as base64url so
 * no shell between the host and the phone can strip its quotes:
 *
 *   adb shell am broadcast -n com.passmanager.dev/com.passmanager.pairing.AdbQrReceiver --es qr64 <base64url>
 *
 * The receiver demands android.permission.DUMP: the adb shell holds it, and of installed apps only
 * privileged system ones or one granted it over adb; each can already do far more to the device
 * than pair a .dev build.
 * Release and bench builds have their own AdbQr, which takes nothing, and no receiver at all
 * (tools/ci/assert-release-has-no-test-code.sh).
 */
internal object AdbQr {
    private class Offer(val text: String, val taken: CompletableDeferred<Boolean>)

    private val inbox = MutableSharedFlow<Offer>(extraBufferCapacity = 1)

    /** Run by the scan screen while it is open: hands each text to [onText] and reports its answer. */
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

/**
 * Result code [Taken]: the scan screen took the text and pairing goes on; [Refused]: it refused
 * it (damaged or expired, said on screen; or the app may not reach the local network yet);
 * [NotTaken]: no text, or no scan screen open to answer within [AnswerTimeoutMs].
 */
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
