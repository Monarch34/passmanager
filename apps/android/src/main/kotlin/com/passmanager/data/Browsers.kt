package com.passmanager.data

import android.content.pm.PackageManager

/**
 * The browsers whose word about a page's address is believed. A browser is known by the certificate
 * it is signed with; anyone may take its name.
 */
class Browsers(private val packages: PackageManager) {

    /** The manifest's `<queries>` has to name a package, or Android reports it as signed by nothing. */
    fun isKnown(packageName: String): Boolean =
        packageName == ChromePackage &&
            packages.hasSigningCertificate(packageName, ChromeCertificate, PackageManager.CERT_INPUT_SHA256)
}

internal const val ChromePackage = "com.android.chrome"

// Chrome's release key, SHA-256, from https://www.gstatic.com/gpm-passkeys-privileged-apps/apps.json.
private val ChromeCertificate =
    "F0:FD:6C:5B:41:0F:25:CB:25:C3:B5:33:46:C8:97:2F:AE:30:F8:EE:74:11:DF:91:04:80:AD:6B:2D:60:DB:83"
        .split(':').map { it.toInt(radix = 16).toByte() }.toByteArray()
