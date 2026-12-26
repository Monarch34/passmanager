package com.passmanager.tools

import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import android.os.Handler
import android.view.Choreographer
import java.lang.reflect.Field
import kotlin.coroutines.CoroutineContext
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import com.passmanager.ui.components.LocalNotices
import com.passmanager.ui.components.LocalReducedMotion
import com.passmanager.ui.components.rememberNotices
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.passmanager.ui.theme.PassManagerTheme
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.android.asCoroutineDispatcher
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.time.Duration
import kotlin.test.assertTrue

/** [name] goes into the file's name. */
class Phone(val name: String, val qualifiers: String)

val Phones = listOf(
    Phone("small", "w360dp-h640dp-xhdpi"),
    Phone("large", "w412dp-h892dp-xxhdpi"),
)

/**
 * The large phone sideways, just wide enough for the list and an entry side by side; a tablet upright, which is
 * not; and the tablet turned, which is.
 */
val WideWindows = listOf(
    Phone("landscape", "w892dp-h412dp-land-mdpi"),
    Phone("tablet", "w800dp-h1280dp-port-mdpi"),
    Phone("tablet-land", "w1280dp-h800dp-land-mdpi"),
)

/**
 * Draws screens on the build machine, inside the application's own theme and root Surface, into
 * `build/ui-previews/` for a person to look at. A test asserts only that something was painted: a pixel
 * comparison would fail on every font update.
 *
 * A test class needs `@RunWith(RobolectricTestRunner::class)`, `@GraphicsMode(NATIVE)` and
 * `@Config(sdk = [RenderSdk])`.
 */
object ScreenRenderer {

    /** Android 15: Robolectric's images from 16 on need Java 21, and this build is on 17. */
    const val RenderSdk = 35

    private const val FrameMs = 16L

    /** Long enough for a new question to take a yes (`rememberArmed`). */
    private const val SettleMs = 800L

    private val out = File("build/ui-previews")

    /** Draws [content] on every phone in both themes. [fontScale] is the system's font size, up to 2.0. */
    fun drawEverywhere(
        name: String,
        hasCamera: Boolean = true,
        fontScale: Float = 1f,
        phones: List<Phone> = Phones,
        content: @Composable () -> Unit,
    ) {
        out.mkdirs()
        for (phone in phones) for (dark in listOf(false, true)) {
            val bitmap = render(phone, dark, hasCamera, fontScale, content)
            val file = "$name-${phone.name}-${if (dark) "dark" else "light"}"
            assertTrue(distinctColours(bitmap) > 8, "$file painted nothing worth the name")
            File(out, "$file.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    fun render(
        phone: Phone,
        dark: Boolean,
        hasCamera: Boolean,
        fontScale: Float,
        content: @Composable () -> Unit,
    ): Bitmap = onScreen(phone, dark, hasCamera, fontScale, content) { activity ->
        val view = activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        bitmap
    }

    fun <T> onScreen(
        phone: Phone,
        dark: Boolean,
        hasCamera: Boolean,
        fontScale: Float,
        content: @Composable () -> Unit,
        inspect: (ComponentActivity) -> T,
    ): T {
        RuntimeEnvironment.setQualifiers(phone.qualifiers)
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application.packageManager)
            .setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, hasCamera)
        // No resource qualifier exists for it, and setting the qualifiers replaces the configuration.
        @Suppress("DEPRECATION")
        application.resources.updateConfiguration(
            Configuration(application.resources.configuration).apply { this.fontScale = fontScale },
            application.resources.displayMetrics,
        )
        // Left to its default, the simulated choreographer runs the next frame at once, and a progress ring
        // keeps the looper busy without the clock moving.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FrameMs))

        freshUiDispatcher()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                PassManagerTheme(dark) {
                    // Without animations: the simulated frame clock does not drive Compose's reliably, and a
                    // screen halfway through a fade is nothing to review.
                    CompositionLocalProvider(
                        LocalNotices provides rememberNotices(),
                        LocalReducedMotion provides true,
                    ) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize()) { content() }
                        }
                    }
                }
            }
            // Not `idle()`: a looper with an endless animation on it is never idle.
            repeat((SettleMs / FrameMs).toInt()) {
                Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FrameMs))
            }

            return inspect(activity)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /**
     * Gives Compose a dispatcher that is not stuck. `AndroidUiDispatcher.Main` is one for the process, and it
     * asks for no callback while it thinks one is pending. Robolectric drops pending callbacks between test
     * methods, so from the second method on nothing recomposes and no effect starts, without an error.
     *
     * A new one is built through the private constructor and put into `Main`'s static final field through
     * `Unsafe`. `HarnessEffectsTest` fails if that stops working.
     */
    private fun freshUiDispatcher() {
        val type = AndroidUiDispatcher::class.java
        val constructor = type.getDeclaredConstructor(Choreographer::class.java, Handler::class.java)
            .apply { isAccessible = true }
        val handler = Handler(Looper.getMainLooper())
        val dispatcher = constructor.newInstance(Choreographer.getInstance(), handler)
        val context: CoroutineContext = OnSimulatedClock(dispatcher, handler) + dispatcher.frameClock

        type.getDeclaredField("currentThread").apply { isAccessible = true }
            .let { (it.get(null) as ThreadLocal<*>).remove() }

        val main = type.getDeclaredField("Main\u0024delegate").apply { isAccessible = true }
        val unsafeType = Class.forName("sun.misc.Unsafe")
        val unsafe = unsafeType.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val base = unsafeType.getMethod("staticFieldBase", Field::class.java).invoke(unsafe, main)
        val offset = unsafeType.getMethod("staticFieldOffset", Field::class.java).invoke(unsafe, main) as Long
        unsafeType.getMethod("putObject", Any::class.java, Long::class.javaPrimitiveType, Any::class.java)
            .invoke(unsafe, base, offset, lazyOf(context))
    }

    /** [ui] has no `delay` of its own, so an effect that waits would wait on the machine's clock. */
    @OptIn(InternalCoroutinesApi::class)
    private class OnSimulatedClock(private val ui: CoroutineDispatcher, handler: Handler) :
        CoroutineDispatcher(), Delay by handler.asCoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = ui.dispatch(context, block)
    }

    /** A blank or single-colour image has a handful of colours; a drawn screen has hundreds. */
    private fun distinctColours(bitmap: Bitmap): Int {
        val seen = HashSet<Int>()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (i in pixels.indices step 7) seen += pixels[i]
        return seen.size
    }
}
