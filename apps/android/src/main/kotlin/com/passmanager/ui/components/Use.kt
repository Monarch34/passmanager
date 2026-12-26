package com.passmanager.ui.components

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Called by each field that is typed in: Android tells an activity about touches and keys, but not about
 * what an on-screen keyboard writes.
 */
val LocalUse = staticCompositionLocalOf<() -> Unit> { {} }
