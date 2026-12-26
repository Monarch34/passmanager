package com.passmanager.desktop.data

import com.passmanager.desktop.ui.theme.ThemeChoice
import java.util.prefs.Preferences

/**
 * The handful of settings that are about this machine rather than about the vault.
 *
 * Persisted with `java.util.prefs`, which is the platform's own store (the registry on Windows,
 * a file under `~/.java` on Linux) and needs no dependency. Nothing here is sensitive: a theme
 * choice, two timers and one feature switch.
 */
class DesktopPreferences(private val node: Preferences = Preferences.userRoot().node("com.passmanager.desktop")) {

    var theme: ThemeChoice
        get() = node.get(KeyTheme, null).let { kept -> ThemeChoice.entries.firstOrNull { it.name == kept } } ?: ThemeChoice.System
        set(value) = node.put(KeyTheme, value.name)

    /** Minutes of no keyboard or pointer activity before the vault locks itself. 0 = never. */
    var autoLockMinutes: Int
        get() = node.getInt(KeyAutoLock, DefaultAutoLockMinutes).coerceIn(0, 240)
        set(value) = node.putInt(KeyAutoLock, value.coerceIn(0, 240))

    /**
     * Whether minimising the window locks the vault. Off by default: GNOME reports a window left
     * on another workspace as minimised, and going there and back would end the session.
     */
    var lockOnMinimize: Boolean
        get() = node.getBoolean(KeyLockOnMinimize, false)
        set(value) = node.putBoolean(KeyLockOnMinimize, value)

    /** Seconds a copied secret stays on the clipboard. 0 = leave it there. */
    var clipboardClearSeconds: Int
        get() = node.getInt(KeyClipboardClear, DefaultClipboardClearSeconds).coerceIn(0, 600)
        set(value) = node.putInt(KeyClipboardClear, value.coerceIn(0, 600))

    /**
     * Whether the optional local safe is switched on. Off by default: the desktop is an agent
     * for the phone's vault, and a second vault on this machine is a deliberate choice.
     */
    var localSafeEnabled: Boolean
        get() = node.getBoolean(KeyLocalSafe, false)
        set(value) = node.putBoolean(KeyLocalSafe, value)

    /** The window as it was last left, its title bar included, in dp. */
    var windowWidth: Int
        get() = node.getInt(KeyWindowWidth, DefaultWindowWidth)
        set(value) = node.putInt(KeyWindowWidth, value)

    var windowHeight: Int
        get() = node.getInt(KeyWindowHeight, DefaultWindowHeight)
        set(value) = node.putInt(KeyWindowHeight, value)

    companion object {
        /**
         * Every screen whole and nothing around it: the pairing card with its steps beside the
         * code needs 688 dp of width, the settings 688, and the card with the reason for a new code
         * 701 of height. A lower screen gets what it has room for (`AppWindow`).
         */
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

        /** Settings that live and die with the process, for tests and previews. */
        fun inMemory(): DesktopPreferences =
            DesktopPreferences(Preferences.userRoot().node("com.passmanager.desktop.ephemeral-" + System.nanoTime()))
    }
}
