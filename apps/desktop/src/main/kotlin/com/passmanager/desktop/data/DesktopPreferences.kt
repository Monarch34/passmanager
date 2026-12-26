package com.passmanager.desktop.data

import com.passmanager.desktop.ui.theme.ThemeChoice
import java.util.prefs.Preferences

/** Settings of this machine, kept by `java.util.prefs`. Nothing here is secret. */
class DesktopPreferences(private val node: Preferences = Preferences.userRoot().node("com.passmanager.desktop")) {

    var theme: ThemeChoice
        get() = node.get(KeyTheme, null).let { kept -> ThemeChoice.entries.firstOrNull { it.name == kept } } ?: ThemeChoice.System
        set(value) = node.put(KeyTheme, value.name)

    /** 0 = never. */
    var autoLockMinutes: Int
        get() = node.getInt(KeyAutoLock, DefaultAutoLockMinutes).coerceIn(0, 240)
        set(value) = node.putInt(KeyAutoLock, value.coerceIn(0, 240))

    /** Off by default: GNOME reports a window left on another workspace as minimised. */
    var lockOnMinimize: Boolean
        get() = node.getBoolean(KeyLockOnMinimize, false)
        set(value) = node.putBoolean(KeyLockOnMinimize, value)

    /** 0 = leave it there. */
    var clipboardClearSeconds: Int
        get() = node.getInt(KeyClipboardClear, DefaultClipboardClearSeconds).coerceIn(0, 600)
        set(value) = node.putInt(KeyClipboardClear, value.coerceIn(0, 600))

    var localSafeEnabled: Boolean
        get() = node.getBoolean(KeyLocalSafe, false)
        set(value) = node.putBoolean(KeyLocalSafe, value)

    /** In dp, title bar included. */
    var windowWidth: Int
        get() = node.getInt(KeyWindowWidth, DefaultWindowWidth)
        set(value) = node.putInt(KeyWindowWidth, value)

    var windowHeight: Int
        get() = node.getInt(KeyWindowHeight, DefaultWindowHeight)
        set(value) = node.putInt(KeyWindowHeight, value)

    companion object {
        /** The least that shows every screen whole: the pairing card needs the width, its reason for a new code the height. */
        const val DefaultWindowWidth = 720
        const val DefaultWindowHeight = 704

        const val DefaultAutoLockMinutes = 5
        const val DefaultClipboardClearSeconds = 30

        private const val KeyTheme = "theme"
        private const val KeyAutoLock = "auto_lock_minutes"
        private const val KeyLockOnMinimize = "lock_on_minimize"
        private const val KeyClipboardClear = "clipboard_clear_seconds"
        private const val KeyLocalSafe = "local_safe_enabled"
        private const val KeyWindowWidth = "window_width"
        private const val KeyWindowHeight = "window_height"

        /** A node of its own, for tests and previews. */
        fun inMemory(): DesktopPreferences =
            DesktopPreferences(Preferences.userRoot().node("com.passmanager.desktop.ephemeral-" + System.nanoTime()))
    }
}
