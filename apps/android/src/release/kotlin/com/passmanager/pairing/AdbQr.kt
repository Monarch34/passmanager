package com.passmanager.pairing

/** Shipped builds take a QR only through the camera. */
internal object AdbQr {
    @Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
    suspend fun serve(onText: (String) -> Boolean) = Unit
}
