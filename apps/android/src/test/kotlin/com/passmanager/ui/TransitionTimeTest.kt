package com.passmanager.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import com.passmanager.app.AppModel
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.Route
import com.passmanager.app.save
import com.passmanager.design.Motion
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.tools.ScreenRenderer
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// ADR-0002 Budgets: every transition <= 250 ms. Frames come every 16 ms, so the last one may
// land up to one step after the animation's end.
private const val FrameStepMs = 16L
private const val SettleMs = 500L
private const val WatchMs = 1_000L
private const val MaxTransitionMs = Motion.MAX_MS + FrameStepMs
private const val TestPassphrase = "correct horse battery staple"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TransitionTimeTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `R-PERF-10 opening an entry from the list moves for at most 250 ms`() {
        val app = AppHost(rule)
        populateVault(app)

        val span = transitionSpan(app) { rule.onNode(buttonNamed("Account 1")).performClick() }

        assertWithinBudget(span, "list -> entry")
    }

    @Test
    fun `R-PERF-10 going back from an entry moves for at most 250 ms`() {
        val app = AppHost(rule)
        val item = populateVault(app)
        app.model.open(Route.Entry(item.id.value))

        val span = transitionSpan(app) { rule.onNode(buttonNamed("Back")).performClick() }

        assertWithinBudget(span, "entry -> list")
    }

    private fun assertWithinBudget(span: Long, what: String) {
        // Control: a transition that is not drawn at all (animations off under the test runner)
        // would pass any budget.
        assertTrue(span >= FrameStepMs, "$what: drew for ${span} ms; the transition was not animated")
        assertTrue(span <= MaxTransitionMs, "$what: drew for $span ms, budget ${Motion.MAX_MS} ms")
    }

    private fun populateVault(app: AppHost): VaultItem {
        app.model.create(TestPassphrase)
        assertEquals(AppModel.Phase.Unlocked, app.model.phase, app.model.failure)
        val item = VaultItem(
            id = ItemId.random(),
            createdAt = 1L,
            updatedAt = 1L,
            payload = ItemPayload.Login(
                title = "Account 1",
                username = "user1@example.com",
                password = SecretText.of("test-pass-1"),
            ),
        )
        app.model.save(item)
        return item
    }

    /** Milliseconds from the first frame that changes the screen after [trigger] to the last one. */
    private fun transitionSpan(app: AppHost, trigger: () -> Unit): Long {
        rule.mainClock.autoAdvance = false
        try {
            app.launch()
            advanceInSteps(SettleMs)
            val decor = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(decor.width.coerceAtLeast(1), decor.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            try {
                // Same draw driving as IdleDrawTest: Robolectric has no window surface.
                rule.runOnUiThread { decor.draw(canvas) }
                advanceInSteps(SettleMs)
                rule.runOnUiThread { decor.draw(canvas) }

                // A frame counts only if its pixels differ from the frame before: the frame that
                // takes the new state but has not moved anything yet is not part of the motion.
                var previous = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                val frames = mutableListOf<Long>()
                var now = 0L
                val listener = ViewTreeObserver.OnPreDrawListener {
                    decor.draw(canvas)
                    if (!bitmap.sameAs(previous)) {
                        frames += now
                        previous.recycle()
                        previous = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    }
                    true
                }
                val observer = decor.viewTreeObserver
                rule.runOnUiThread { observer.addOnPreDrawListener(listener) }
                try {
                    trigger()
                    while (now < WatchMs) {
                        rule.mainClock.advanceTimeBy(FrameStepMs)
                        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FrameStepMs))
                        now += FrameStepMs
                    }
                } finally {
                    rule.runOnUiThread { if (observer.isAlive) observer.removeOnPreDrawListener(listener) }
                }
                previous.recycle()
                assertTrue(frames.isNotEmpty(), "nothing changed on screen after the trigger")
                return frames.last() - frames.first()
            } finally {
                bitmap.recycle()
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    private fun advanceInSteps(durationMs: Long) {
        var elapsed = 0L
        while (elapsed < durationMs) {
            rule.mainClock.advanceTimeBy(FrameStepMs)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FrameStepMs))
            elapsed += FrameStepMs
        }
    }
}
