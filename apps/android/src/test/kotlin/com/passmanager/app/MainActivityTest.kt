package com.passmanager.app

import android.Manifest
import androidx.lifecycle.ViewModelProvider
import com.passmanager.pairing.PairingModel
import com.passmanager.pairing.SocketDesktop
import com.passmanager.tools.ScreenRenderer
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** When a session with a desktop ends as the activity goes off the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class MainActivityTest {

    private val desktop = SocketDesktop()
    private val activity: ActivityController<MainActivity>
    private val model: AppModel

    init {
        // Granted at install on a phone; Robolectric grants nothing by itself.
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        model = ViewModelProvider(activity.get())[AppModel::class.java]
    }

    @AfterTest
    fun releaseEverything() {
        model.pairing.disconnect()
        desktop.close()
    }

    /** Live from the scan on; nothing answers at the address in the code, and nothing here waits for it. */
    private fun scan() {
        model.pairing.open()
        assertTrue(model.pairing.scanned(desktop.qrText))
    }

    private fun ended(): String? = (model.pairing.screen as? PairingModel.Screen.Ended)?.message

    @Test
    fun `R-LINK-17 the desktop is told as soon as another application is in front`() {
        scan()
        activity.topActivityResumed(false)
        assertEquals(PairingModel.LeftTheApp, ended())
    }

    @Test
    fun `R-LINK-17 the desktop is told on pause`() {
        scan()
        activity.pause()
        assertEquals(PairingModel.LeftTheApp, ended())
    }

    @Test
    fun `R-LINK-17 the file picker does not end the session`() {
        scan()
        model.itemsModel.pickerOpened()
        activity.pause()
        assertNotEquals(PairingModel.LeftTheApp, ended())
    }

    @Test
    fun `R-LINK-17 turning the phone does not end the session`() {
        scan()
        activity.recreate()
        assertNotEquals(PairingModel.LeftTheApp, ended())
    }
}
