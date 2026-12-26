package com.passmanager.desktop.ui.theme

import com.passmanager.design.Bundled
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The desktop's half of the pin in [Bundled].
 *
 * The phone and this application keep their own copies of the same files — one compiled into
 * `res/`, one on the class path — and nothing but this pair of tests stops the two from drifting
 * apart. A face updated on one side and forgotten on the other would give the owner two products
 * that no longer look alike, which is the whole thing ADR-0002 set out to end.
 */
class BundledFilesTest {

    @Test
    fun `each face is the file core design pinned`() {
        for (face in Bundled.faces) {
            assertEquals(face.sha256, sha256("fonts/${face.desktop}"), "${face.desktop} is not the pinned file")
        }
    }

    @Test
    fun `each licence text is the file core design pinned`() {
        for (licence in Bundled.licences) {
            assertEquals(licence.sha256, sha256(licence.desktop), "${licence.work}'s licence is not the pinned text")
        }
    }

    private fun sha256(path: String): String {
        val stream = assertNotNull(javaClass.classLoader.getResourceAsStream(path), "$path is not in the package")
        val bytes = stream.use { it.readBytes() }
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
