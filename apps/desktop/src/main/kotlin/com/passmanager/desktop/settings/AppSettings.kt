package com.passmanager.desktop.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.desktop.data.DesktopPreferences
import com.passmanager.desktop.ui.theme.ThemeChoice

/**
 * The preferences as Compose state: read once at start, written through on every change, so a
 * switch in the settings pane is felt by the window that owns the idle timer in the same
 * frame, and survives the next launch.
 */
class AppSettings(private val prefs: DesktopPreferences) {

    private var themeState by mutableStateOf(prefs.theme)
    var theme: ThemeChoice
        get() = themeState
        set(value) {
            themeState = value
            prefs.theme = value
        }

    private var autoLockState by mutableStateOf(prefs.autoLockMinutes)
    var autoLockMinutes: Int
        get() = autoLockState
        set(value) {
            autoLockState = value
            prefs.autoLockMinutes = value
        }

    private var lockOnMinimizeState by mutableStateOf(prefs.lockOnMinimize)
    var lockOnMinimize: Boolean
        get() = lockOnMinimizeState
        set(value) {
            lockOnMinimizeState = value
            prefs.lockOnMinimize = value
        }

    private var clipboardState by mutableStateOf(prefs.clipboardClearSeconds)
    var clipboardClearSeconds: Int
        get() = clipboardState
        set(value) {
            clipboardState = value
            prefs.clipboardClearSeconds = value
        }

    private var localSafeState by mutableStateOf(prefs.localSafeEnabled)
    var localSafeEnabled: Boolean
        get() = localSafeState
        set(value) {
            localSafeState = value
            prefs.localSafeEnabled = value
        }
}
