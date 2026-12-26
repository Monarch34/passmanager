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

/** True when animations are turned off or battery saver is on. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Read once and not watched: a change is seen when the activity is built again. */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val saving = context.getSystemService<PowerManager>()?.isPowerSaveMode == true
        saving || !ValueAnimator.areAnimatorsEnabled()
    }
}

/**
 * A fade through that ends at [Motion.MAX_MS] (R-PERF-10). [still] is [LocalReducedMotion], passed in
 * because a transition spec is not composable and cannot read it.
 */
fun AnimatedContentTransitionScope<*>.routeChange(still: Boolean): ContentTransform =
    if (still) {
        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
    } else {
        fadeIn(tween(durationMillis = Motion.STANDARD_MS, delayMillis = Motion.MAX_MS - Motion.STANDARD_MS)) togetherWith
            fadeOut(tween(durationMillis = Motion.EXIT_MS))
    }
