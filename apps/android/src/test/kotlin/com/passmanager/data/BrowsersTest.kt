package com.passmanager.data

import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.SignedPackages
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which applications are believed about the address of the page they show. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], shadows = [SignedPackages::class])
class BrowsersTest {

    private val browsers = Browsers(RuntimeEnvironment.getApplication().packageManager)

    init {
        SignedPackages.signers.clear()
    }

    @Test
    fun `R-AUTOFILL-05 Chrome is known when signed by its release key`() {
        SignedPackages.signers["com.android.chrome"] = SignedPackages.ChromeRelease
        assertTrue(browsers.isKnown("com.android.chrome"))
    }

    @Test
    fun `R-AUTOFILL-05 an application named like Chrome but signed by another key is not known`() {
        SignedPackages.signers["com.android.chrome"] = ByteArray(32)
        assertFalse(browsers.isKnown("com.android.chrome"))
    }

    @Test
    fun `R-AUTOFILL-05 an application signed by Chrome's key is not known when it has another name`() {
        SignedPackages.signers["com.example.browser"] = SignedPackages.ChromeRelease
        assertFalse(browsers.isKnown("com.example.browser"))
    }
}
