package com.passmanager.ui.components

import android.animation.ValueAnimator
import android.os.PowerManager
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.getSystemService
import com.passmanager.design.Motion

/**
 * Whether this phone has been asked to move less.
 *
 * Two settings say so and they mean different things. "Remove animations" in accessibility sets
 * every animator's duration scale to zero, and is the request of someone for whom movement is a
 * symptom rather than a decoration. Battery saver turns animations off to save power. Either way
 * the answer here is the same, and honouring it is not optional: a transition nobody asked for is
 * one more thing between the owner and a password.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * Reads the two settings.
 *
 * Read once per composition of the activity's content rather than watched: both change through
 * a system screen the owner has to leave this application to reach, and coming back recomposes.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val saving = context.getSystemService<PowerManager>()?.isPowerSaveMode == true
        saving || !ValueAnimator.areAnimatorsEnabled()
    }
}

/**
 * One screen giving way to the next.
 *
 * A fade through, not a slide: this application's routes are not laid out side by side — there
 * is no direction in which Settings is to the right of the vault — and a slide would claim one.
 * [Motion.STANDARD_MS] in, [Motion.EXIT_MS] out. The outgoing screen starts leaving first, so the
 * two are never both at full strength, and the incoming one starts as late as the ceiling
 * allows: the whole change ends at [Motion.MAX_MS] (R-PERF-10).
 *
 * [still] is [LocalReducedMotion], read by the caller: a transition spec is an ordinary lambda,
 * not a composable one, so it cannot read the composition itself.
 */
fun AnimatedContentTransitionScope<*>.routeChange(still: Boolean): ContentTransform =
    if (still) {
        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
    } else {
        fadeIn(tween(durationMillis = Motion.STANDARD_MS, delayMillis = Motion.MAX_MS - Motion.STANDARD_MS)) togetherWith
            fadeOut(tween(durationMillis = Motion.EXIT_MS))
    }
