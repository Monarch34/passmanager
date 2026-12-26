package com.passmanager.pairing

/** The shipped builds take a QR only through the camera; the debug build's AdbQr says why it exists. */
internal object AdbQr {
    @Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
    suspend fun serve(onText: (String) -> Boolean) = Unit
}
