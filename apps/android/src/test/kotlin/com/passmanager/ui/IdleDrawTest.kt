package com.passmanager.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import com.passmanager.app.AppModel
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.Route
import com.passmanager.app.save
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.robots.textFieldNamed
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

// ADR-0002 Budgets ("Idle"): 0 draws in 5 s simulated on idle screens; focused field <= 2 draws/s.
private const val IdleWindowMs = 5_000L
private const val SettleMs = 500L
private const val FrameStepMs = 16L
private const val MaxFocusedDrawsPerSecond = 2
private const val MaxFocusedDraws = (IdleWindowMs / 1_000L).toInt() * MaxFocusedDrawsPerSecond
private const val SampleEntryCount = 3
private const val TestPassphrase = "correct horse battery staple"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IdleDrawTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `R-PERF-05 lock screen draws nothing in 5 s when idle`() {
        val app = AppHost(rule)
        populateVault(app)
        app.model.lock()
        assertEquals(AppModel.Phase.Locked, app.model.phase)

        val draws = launchAndCountIdleDraws(app) {
            app.unlock.showsLocked()
            rule.runOnUiThread { rule.activity.currentFocus?.clearFocus() }
        }
        assertEquals(0, draws, "Expected 0 draws on idle lock screen over ${IdleWindowMs}ms, got $draws")
    }

    @Test
    fun `R-PERF-05 list screen draws nothing in 5 s when idle`() {
        val app = AppHost(rule)
        populateVault(app)

        val draws = launchAndCountIdleDraws(app) {
            app.list.showsItem("Account 1")
        }
        assertEquals(0, draws, "Expected 0 draws on idle list screen over ${IdleWindowMs}ms, got $draws")
    }

    @Test
    fun `R-PERF-05 entry detail draws nothing in 5 s when idle`() {
        val app = AppHost(rule)
        val items = populateVault(app)
        app.model.open(Route.Entry(items.first().id.value))

        val draws = launchAndCountIdleDraws(app) {
            app.detail.showsTitle("Account 1")
        }
        assertEquals(0, draws, "Expected 0 draws on idle entry detail over ${IdleWindowMs}ms, got $draws")
    }

    @Test
    fun `R-PERF-05 a focused text field draws at most twice a second for its cursor`() {
        val app = AppHost(rule)
        populateVault(app)

        val draws = launchAndCountIdleDraws(app) {
            app.list.showsItem("Account 1")
            val search = rule.onNode(textFieldNamed("Search the vault"))
            search.performClick()
            advanceInSteps(SettleMs)
            search.assertIsFocused()
        }
        assertTrue(
            draws > 0,
            "Positive control failed: focused search field drew 0 times in ${IdleWindowMs}ms",
        )
        assertTrue(
            draws <= MaxFocusedDraws,
            "Focused search field drew $draws times in ${IdleWindowMs}ms, exceeding $MaxFocusedDraws",
        )
    }

    private fun populateVault(app: AppHost): List<VaultItem> {
        app.model.create(TestPassphrase)
        assertEquals(AppModel.Phase.Unlocked, app.model.phase, app.model.failure)
        return (1..SampleEntryCount).map { index ->
            val item = VaultItem(
                id = ItemId.random(),
                createdAt = index.toLong(),
                updatedAt = index.toLong(),
                payload = ItemPayload.Login(
                    title = "Account $index",
                    username = "user$index@example.com",
                    password = SecretText.of("test-pass-$index"),
                ),
            )
            app.model.save(item)
            item
        }
    }

    /**
     * Launches [app] with [rule.mainClock] paused so Compose's test InfiniteAnimationPolicy does
     * not cancel infinite animations before the idle window starts.
     */
    private fun launchAndCountIdleDraws(app: AppHost, prepare: () -> Unit): Int {
        rule.mainClock.autoAdvance = false
        try {
            app.launch()
            advanceInSteps(SettleMs)
            prepare()
            return countDrawsOn(rule.activity.window.decorView)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    private fun countDrawsOn(decor: View): Int {
        val bitmap = Bitmap.createBitmap(
            decor.width.coerceAtLeast(1),
            decor.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        try {
            // Robolectric's ViewRootImpl has no window surface, so performDraw() skips
            // OnDrawListener and decor.draw(). Driving decor.draw() on OnPreDrawListener keeps
            // Compose's draw-phase observers subscribed and counts every scheduled draw pass.
            rule.runOnUiThread { decor.draw(canvas) }
            advanceInSteps(SettleMs)
            rule.runOnUiThread { decor.draw(canvas) }

            var draws = 0
            val listener = ViewTreeObserver.OnPreDrawListener {
                draws++
                decor.draw(canvas)
                true
            }
            val observer = decor.viewTreeObserver
            rule.runOnUiThread { observer.addOnPreDrawListener(listener) }
            try {
                advanceInSteps(IdleWindowMs)
            } finally {
                rule.runOnUiThread {
                    if (observer.isAlive) observer.removeOnPreDrawListener(listener)
                }
            }
            return draws
        } finally {
            bitmap.recycle()
        }
    }

    private fun advanceInSteps(durationMs: Long) {
        var elapsed = 0L
        while (elapsed < durationMs) {
            val step = minOf(FrameStepMs, durationMs - elapsed)
            rule.mainClock.advanceTimeBy(step)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
            elapsed += step
        }
    }
}
