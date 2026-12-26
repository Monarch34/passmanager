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

/** A phone to draw on: a name for the file, and the screen as Android's resource qualifiers spell it. */
class Phone(val name: String, val qualifiers: String)

/** A small phone and a large one. Between them is every width the layouts have to survive. */
val Phones = listOf(
    Phone("small", "w360dp-h640dp-xhdpi"),
    Phone("large", "w412dp-h892dp-xxhdpi"),
)

/**
 * The windows past a phone held upright: the large phone turned sideways, which is just wide
 * enough for the list and an entry side by side; a tablet upright, which is not and centres
 * one column; and the same tablet turned, which is. Drawn at the lowest density so the
 * pictures stay a size a person can open.
 */
val WideWindows = listOf(
    Phone("landscape", "w892dp-h412dp-land-mdpi"),
    Phone("tablet", "w800dp-h1280dp-port-mdpi"),
    Phone("tablet-land", "w1280dp-h800dp-land-mdpi"),
)

/**
 * Draws a screen of the application on the build machine, under Robolectric's simulated
 * Android with its real (native) graphics.
 *
 * The phone's counterpart of the desktop's `UiPreviewRenderer`, and for the same reason: a
 * screen that throws while composing, or paints nothing, should fail a build rather than meet
 * its first user. Screens are drawn through the same composables the application uses, inside
 * the same theme and the same root Surface, so nothing can be shown here that the application
 * does not show. The images land in `build/ui-previews/` for a person to look at; what a test
 * asserts is only that something was painted, because a pixel comparison would fail on every
 * font update and teach everyone to ignore it.
 *
 * A test class that uses this is annotated `@RunWith(RobolectricTestRunner::class)`,
 * `@GraphicsMode(NATIVE)` and `@Config(sdk = [RenderSdk])`.
 */
object ScreenRenderer {

    /**
     * Android 15, not the 17 the application targets: the simulated images from 16 on need a
     * Java 21 runtime and this build is on 17 by decision (see the catalog). What is proven is
     * that this application's own composables compose and paint, which does not turn on the
     * platform version underneath them.
     */
    const val RenderSdk = 35

    private const val FrameMs = 16L

    /**
     * Fifty frames: the first composition, its layout, the draw that follows, and the moments in
     * which a question that has just come up takes no yes (`rememberArmed`).
     */
    private const val SettleMs = 800L

    private val out = File("build/ui-previews")

    /**
     * Draws [content] on every phone in both themes, checks each was painted, and saves them as
     * `<name>-…png`.
     *
     * [fontScale] is the system font-size setting. Android's own range reaches 2.0, and a screen
     * that is only ever drawn at 1.0 is a screen nobody has seen the way a good third of people
     * use their phone.
     */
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
        // There is no resource qualifier for the font-size setting, so it is set on the
        // configuration itself, after the qualifiers, which replace it.
        @Suppress("DEPRECATION")
        application.resources.updateConfiguration(
            Configuration(application.resources.configuration).apply { this.fontScale = fontScale },
            application.resources.displayMetrics,
        )
        // Frames sixteen milliseconds apart on the simulated clock, as on a phone. Left to its
        // default the simulated choreographer runs the next frame at once, and a progress ring
        // — an animation with no last frame — then keeps the looper busy for minutes of real
        // time without the clock moving at all.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FrameMs))

        freshUiDispatcher()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                PassManagerTheme(dark) {
                    // The same host MainActivity puts inside the unlocked phase. Screens that say
                    // something to the owner — "copied, the clipboard clears in 30 seconds" — read
                    // it from the composition, and without it they would not draw here at all. It
                    // is provided at the top of the harness rather than per scenario because every
                    // screen drawn here is a screen of the running application; what the local
                    // still catches is production code reaching for it outside that phase.
                    // Drawn as a phone that has been asked not to animate. Two reasons, and both
                    // are about honesty: a still picture of a screen caught halfway through a fade
                    // is a picture of nothing anybody sees, and this machine's simulated frame
                    // clock does not reliably drive Compose's, so "halfway" here would not even be
                    // a real halfway. What the harness reviews is the settled screen — which is
                    // also exactly what a phone with animations turned off shows.
                    CompositionLocalProvider(
                        LocalNotices provides rememberNotices(),
                        LocalReducedMotion provides true,
                    ) {
                        // The same Surface MainActivity puts behind every screen. It is part of what is
                        // being proven: it is what gives unstyled text a colour fit for the theme, and
                        // the first run of these tests without it drew black titles on a black screen
                        // — in the application too.
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize()) { content() }
                        }
                    }
                }
            }
            // A bounded wait, not `idle()`: a looper with an endless animation on it is never idle.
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
     * Gives Compose a dispatcher that is not stuck.
     *
     * `AndroidUiDispatcher.Main` is one instance for the whole process, and on the main thread
     * everything — the window's Recomposer, every `LaunchedEffect`, every `produceState` —
     * runs on it. It tracks whether it has already asked the Handler and the Choreographer to
     * call it back, and skips asking again while it thinks one is pending. Robolectric drains
     * and resets the queues between test methods, so those callbacks are dropped and the flags
     * stay set: from the second test method in a class onwards the dispatcher accepts work and
     * never schedules itself, so nothing it is given ever runs.
     *
     * The symptom is not an error. The first composition still draws, nothing recomposes, no
     * effect starts, and the picture looks like a finished screen — which is how a detail
     * screen holding three attachments was reviewed as "Nothing attached yet", and how the
     * attachment viewer was reviewed as a spinner.
     *
     * A fresh instance is built here through the private constructor and installed as `Main`,
     * whose backing `Lazy` is replaced through `Unsafe` because it is a static final field.
     * Both are test-only, and `HarnessEffectsTest` fails if either stops working.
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

    /**
     * [ui] with a `delay` on the simulated clock. It has none of its own, so an effect that waits
     * would wait on the machine's, and a picture would show how fast the machine had been.
     */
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
