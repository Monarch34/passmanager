package com.passmanager.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.design.Motion

/** The navigation buttons and the camera's cut-out at the sides, when the device is held sideways. */
val sideInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)

@Composable
fun Modifier.sidesPadding(): Modifier = windowInsetsPadding(sideInsets)

/** Dims what scrolls under the navigation buttons (R-ACCESS-09). Does nothing with gesture navigation. */
@Composable
fun Modifier.dimUnderButtons(): Modifier {
    val buttons = WindowInsets.tappableElement
    val veil = MaterialTheme.colorScheme.background.copy(alpha = ButtonsVeil)
    return drawWithContent {
        drawContent()
        val height = buttons.getBottom(this).toFloat()
        drawRect(veil, Offset(0f, size.height - height), Size(size.width, height))
    }
}

/** [onBack] is null on a screen that has nowhere to go back to. */
@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    backGlyph: String = Glyphs.BACK,
    backLabel: String = "Back",
    titleAlpha: Float = 1f,
    divider: Boolean = false,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .sidesPadding()
                .height(BarHeight.dp)
                .padding(horizontal = Metrics.Space.XXS.dp),
            horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) IconAction(backGlyph, backLabel, onBack) else Spacer(Modifier.padding(start = 12.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = overflow,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = Metrics.Space.XXS.dp)
                    .alpha(titleAlpha)
                    // Faded out, the screen's own large title is the heading, and this copy would be read out twice.
                    .then(
                        if (titleAlpha < 0.5f) Modifier.clearAndSetSemantics { }
                        else Modifier.semantics { heading() }
                    ),
            )
            actions()
        }
        HorizontalDivider(
            thickness = Metrics.Stroke.HAIRLINE.dp,
            color = if (divider) MaterialTheme.colorScheme.outlineVariant else Color.Transparent,
        )
    }
}

/**
 * [heroTitle]: the content draws a large title of its own, and the bar shows [title] once that has scrolled
 * away. [bottom] is pinned above the navigation bar and the keyboard.
 */
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    backGlyph: String = Glyphs.BACK,
    backLabel: String = "Back",
    heroTitle: Boolean = false,
    scroll: ScrollState = rememberScrollState(),
    maxWidth: Int = Metrics.Layout.CONTENT,
    actions: @Composable RowScope.() -> Unit = {},
    bottom: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrolled by remember(scroll) { derivedStateOf { scroll.value > 0 } }
    val handedOver by remember(scroll) { derivedStateOf { scroll.value > HeroHandOverPx } }
    val still = LocalReducedMotion.current
    val titleAlpha by animateFloatAsState(
        targetValue = if (!heroTitle || handedOver) 1f else 0f,
        animationSpec = tween(if (still) 0 else Motion.QUICK_MS),
        label = "bar title",
    )
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).dimUnderButtons()) {
        TopBar(
            title,
            onBack,
            backGlyph = backGlyph,
            backLabel = backLabel,
            titleAlpha = titleAlpha,
            divider = scrolled,
            actions = actions,
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(if (bottom == null) Modifier.imePadding() else Modifier),
        ) {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).sidesPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier
                        .widthIn(max = maxWidth.dp)
                        .fillMaxWidth()
                        .padding(horizontal = Metrics.Space.GUTTER.dp)
                        .padding(top = Metrics.Space.XS.dp, bottom = Metrics.Space.XXL.dp)
                        .then(if (bottom == null) Modifier.navigationBarsPadding() else Modifier),
                    verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
                    content = content,
                )
            }
        }
        if (bottom != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HorizontalDivider(
                    thickness = Metrics.Stroke.HAIRLINE.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Box(
                    Modifier
                        .sidesPadding()
                        .widthIn(max = maxWidth.dp)
                        .fillMaxWidth()
                        .padding(horizontal = Metrics.Space.GUTTER.dp, vertical = Metrics.Space.S.dp),
                ) { bottom() }
            }
        }
    }
}

private const val ButtonsVeil = 0.9f

/** In dp, a Material top app bar's. */
internal const val BarHeight = 64

/** In pixels. */
private const val HeroHandOverPx = 140
