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

/**
 * What the device keeps for itself at the sides when it is held sideways: a bar of navigation
 * buttons at one, the camera's cut-out at the other. Nothing while it is upright.
 */
val sideInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)

/** Keeps what is pressed or read clear of [sideInsets]; what is drawn before it still reaches the edge. */
@Composable
fun Modifier.sidesPadding(): Modifier = windowInsetsPadding(sideInsets)

/**
 * Dims what scrolls under the navigation buttons, which the phone draws over the application: words
 * ran through them (R-ACCESS-09). Nothing on a phone moved by gestures, whose line at the bottom has
 * nothing to press and nothing to read.
 */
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

/**
 * The bar at the top of every screen below the vault: the way back, the screen's name and the
 * screen's own actions, at the end where a thumb on either hand can reach them.
 *
 * [onBack] is null on a screen that has nowhere to go back to. [divider] draws a hairline under
 * the bar, which [ScreenScaffold] turns on once the content has scrolled beneath it, so the bar
 * reads as a surface the content passes under rather than as part of the page. [overflow] is where a
 * title too long for the bar loses its letters.
 */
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
                    // While it is faded out the screen's own large title is the heading; a second,
                    // invisible copy would be read out twice and found twice.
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
 * Every screen below the vault, laid out the same way.
 *
 * A [TopBar], then content that scrolls under it in one column. The column is the full width
 * on a phone and stops at [maxWidth] beyond that, centred, so a form on a tablet is a form and
 * not a row of stretched fields. The system bars are kept clear with their own insets rather
 * than a fixed gap, which is right on a phone with a notch, with gesture navigation, and with
 * the keyboard up.
 *
 * [heroTitle] says the screen draws its own large title at the top of the content (an entry's
 * name); the bar then shows the title only once that has scrolled away, the way the content's
 * own heading hands over to the bar.
 *
 * [bottom] is pinned under the content, above the navigation bar and the keyboard: the place
 * for a form's one action, which must not scroll out of reach.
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

/** Enough that the buttons are read over any page, and it can still be seen to go on under them. */
private const val ButtonsVeil = 0.9f

/** A Material top app bar's height. */
internal const val BarHeight = 64

/** How far an entry's own title scrolls before the bar takes it over, in pixels. */
private const val HeroHandOverPx = 140
