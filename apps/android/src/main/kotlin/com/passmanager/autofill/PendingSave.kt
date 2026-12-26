package com.passmanager.autofill

import android.os.Handler
import android.os.Looper
import com.passmanager.domain.item.SecretText
import java.util.UUID

/**
 * What was typed into a page the owner asked to save. [old] is the password it replaces, empty when
 * the page asked for none.
 */
class Typed(val host: String, val username: String, val password: SecretText, val old: SecretText) {
    fun erase() {
        password.destroy()
        old.destroy()
    }
}

/**
 * What was typed, in memory between Android's prompt and the unlock. One at a time. The
 * intent between the two carries a token in its place: Android keeps intents outside this process.
 */
object PendingSave {
    private val main = Handler(Looper.getMainLooper())
    private val expiry = Runnable(::erase)
    private var held: Pair<String, Typed>? = null

    /** A random token for [typed]. What was held before is erased. */
    fun hold(typed: Typed): String {
        erase()
        val token = UUID.randomUUID().toString()
        held = token to typed
        main.postDelayed(expiry, HeldForMs)
        return token
    }

    /** Once; from then on the taker erases it. Null when it is gone. */
    fun take(token: String): Typed? {
        val (of, typed) = held ?: return null
        if (of != token) return null
        held = null
        return typed
    }

    private fun erase() {
        main.removeCallbacks(expiry)
        held?.second?.erase()
        held = null
    }
}

/** Android opens the screen at once; what is not taken by then never will be. */
private const val HeldForMs = 2 * 60 * 1000L
