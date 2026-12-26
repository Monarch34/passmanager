package com.passmanager.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.application
import com.passmanager.desktop.app.ActivityMonitor
import com.passmanager.desktop.app.AppShell
import com.passmanager.desktop.app.AppWindow
import com.passmanager.desktop.app.IdleLock
import com.passmanager.desktop.app.InstanceClaim
import com.passmanager.desktop.app.SingleInstance
import com.passmanager.desktop.data.AppDirectories
import com.passmanager.desktop.data.DesktopPreferences
import com.passmanager.desktop.data.SecureClipboard
import com.passmanager.desktop.data.appVersion
import com.passmanager.desktop.link.LinkSessionModel
import com.passmanager.desktop.link.LinkSessionModel.LockCause
import com.passmanager.desktop.safe.SafeModel
import com.passmanager.desktop.safe.data.JvmBlobFileStore
import com.passmanager.desktop.safe.data.JvmFreshnessRecord
import com.passmanager.desktop.safe.data.vaultFiles
import com.passmanager.desktop.settings.AboutApp
import com.passmanager.desktop.settings.AppSettings
import com.passmanager.desktop.ui.components.appIcons
import com.passmanager.desktop.ui.theme.ThemeChoice
import com.passmanager.link.LinkSettings
import java.awt.EventQueue
import java.awt.Toolkit
import java.util.concurrent.CompletableFuture
import kotlin.math.roundToInt
import kotlinx.coroutines.future.await

/**
 * Everything the window owns is created here, and locking is decided only here, in [main]'s `lock`: it ends the phone
 * session and locks the safe, and neither holds anything afterwards.
 */
fun main() {
    // Must be set before any AWT class loads.
    System.setProperty("apple.awt.application.name", "PassManager")
    System.setProperty("awt.useSystemAAFontSettings", "on")

    val dataDirectory = AppDirectories.dataDirectory()
    // Before the window and the server: a second launch only asks the running one to come to the front.
    val instance = when (val claim = SingleInstance.claim(dataDirectory)) {
        InstanceClaim.AlreadyRunning -> return
        is InstanceClaim.First -> claim.instance
    }

    // Slow to draw, so it starts before there is a window.
    val icons = CompletableFuture.supplyAsync(::appIcons)
    // On this thread: AWT names the window's class after the main() that starts it, and the dock goes by that class.
    Toolkit.getDefaultToolkit()
    val preferences = DesktopPreferences()

    application {
        val settings = remember { AppSettings(preferences) }
        val scope = rememberCoroutineScope()
        val clipboard = remember { SecureClipboard(scope) { settings.clipboardClearSeconds } }
        val activity = remember { ActivityMonitor() }
        val link = remember {
            LinkSessionModel(clipboard, linkSettings = {
                // "Never" still leaves the session's absolute limit.
                val idle = settings.autoLockMinutes
                if (idle > 0) LinkSettings(idleMs = idle * 60_000L) else LinkSettings(idleMs = LinkSettings().absoluteMs)
            })
        }
        val safe = remember {
            SafeModel(
                vaultFiles(dataDirectory),
                JvmBlobFileStore(dataDirectory),
                JvmFreshnessRecord(dataDirectory),
                clipboard,
                transferFolder = dataDirectory,
            )
        }

        val about = remember { AboutApp(appVersion(), dataDirectory) }

        LaunchedEffect(Unit) { link.start() }

        fun lock(cause: LockCause) {
            link.lock(cause)
            safe.lock()
        }

        AppWindow(
            DpSize(preferences.windowWidth.dp, preferences.windowHeight.dp),
            dark = when (settings.theme) {
                ThemeChoice.System -> null
                ThemeChoice.Dark -> true
                ThemeChoice.Light -> false
            },
            onResize = {
                preferences.windowWidth = it.width.value.roundToInt()
                preferences.windowHeight = it.height.value.roundToInt()
            },
            onCloseRequest = {
                clipboard.clearIfStillOurs()
                link.close()
                safe.close()
                exitApplication()
            },
            onKey = activity::touch,
        ) { windowState ->
            LaunchedEffect(Unit) { window.iconImages = icons.await() }
            DisposableEffect(Unit) {
                val requests = instance.watchShowRequests {
                    EventQueue.invokeLater {
                        windowState.isMinimized = false
                        window.toFront()
                        window.requestFocus()
                    }
                }
                onDispose { requests.close() }
            }

            val holdingSomething = link.holding || safe.holding
            // A safe on its way open counts: it would open behind a minimised window, or to whoever wakes the computer.
            val lockable = holdingSomething || safe.unlocking.busy
            LaunchedEffect(windowState.isMinimized) {
                if (windowState.isMinimized && settings.lockOnMinimize && lockable) lock(LockCause.Minimised)
            }
            IdleLock(activity, minutes = settings.autoLockMinutes, enabled = lockable, onIdle = { lock(LockCause.Idle) })

            // Sees every pointer event first and consumes none.
            val watched = Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        activity.touch()
                    }
                }
            }
            Box(watched) {
                AppShell(link, safe, settings, about, onLock = { lock(LockCause.ByHand) })
            }
        }
    }
}
