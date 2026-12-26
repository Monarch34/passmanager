package com.passmanager.desktop.settings

import com.passmanager.desktop.data.DesktopPreferences
import com.passmanager.desktop.safe.SafeSettingsSection
import com.passmanager.desktop.tools.Fixtures
import com.passmanager.desktop.tools.PressedScreen
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsPaneTest {

    @Test
    fun `R-VERSION-01 the desktop settings name the version in the catalog`() {
        val catalog = File("../../gradle/libs.versions.toml").readLines()
            .first { it.startsWith("appVersion = ") }.substringAfter('"').substringBefore('"')
        PressedScreen(720, 1200) { SettingsPane(AppSettings(DesktopPreferences.inMemory()), Fixtures.About, onBack = {}) {} }
            .use { assertTrue(it.shows("Version $catalog")) }
    }

    @Test
    fun `R-DESKTOP-38 a setting's sentence is never cut, however narrow the window`() {
        val settings = AppSettings(DesktopPreferences.inMemory()).also { it.localSafeEnabled = true }
        val vault = Fixtures.openVault()
        PressedScreen(440, 560) { SettingsPane(settings, Fixtures.About, onBack = {}) { SafeSettingsSection(vault) } }
            .use { assertEquals(emptyList(), it.cutOff()) }
    }
}
