package com.passmanager.desktop.data

import java.util.Properties

/** This build's version (R-VERSION-01): the build writes the resource from the version catalog. */
fun appVersion(): String {
    val resource = checkNotNull(DesktopPreferences::class.java.getResourceAsStream(Resource)) { "$Resource is not on the classpath" }
    return resource.use { Properties().apply { load(it) } }.getProperty("version")
}

private const val Resource = "/app-version.properties"
