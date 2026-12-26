package com.passmanager.tools

import android.content.pm.PackageManager
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowApplicationPackageManager

/**
 * Who signed what, for tests. Robolectric answers `hasSigningCertificate` with "no" to everything,
 * which would let a test of a refusal pass whatever the code asked.
 */
@Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
class SignedPackages : ShadowApplicationPackageManager() {

    @Implementation
    fun hasSigningCertificate(packageName: String, certificate: ByteArray, type: Int): Boolean =
        type == PackageManager.CERT_INPUT_SHA256 && signers[packageName].contentEquals(certificate)

    companion object {
        /** Package name to the SHA-256 of its certificate. A test empties it before it starts. */
        val signers = mutableMapOf<String, ByteArray>()

        /** Written out here as Google publishes it, apart from the application's own copy. */
        val ChromeRelease: ByteArray =
            "F0FD6C5B410F25CB25C3B53346C8972FAE30F8EE7411DF910480AD6B2D60DB83"
                .chunked(2).map { it.toInt(radix = 16).toByte() }.toByteArray()
    }
}
