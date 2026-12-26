package com.passmanager.data

import android.content.Context

/** After how many minutes without use an open vault locks. Read by every window that opens the vault. */
class LockSetting(private val context: Context) {

    // Not in the constructor: it reads a file, which the first screen does not need.
    private val stored by lazy { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }

    /** One of [Choices]. */
    var minutes: Int
        get() = stored.getInt(Minutes, Default).takeIf { it in Choices } ?: Default
        set(value) = stored.edit().putInt(Minutes, value).apply()

    companion object {
        const val Never = 0
        const val Default = 5
        val Choices = listOf(1, 5, 15, 30, Never)

        private const val Minutes = "lock_after_minutes"
    }
}
