package com.passmanager.ui.components

import android.view.ViewGroup
import android.widget.NumberPicker
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.item.CardNumber
import com.passmanager.ui.theme.FieldShape
import java.time.YearMonth

/**
 * A card's expiry: typed as the card prints it, or turned to on the platform's own rollers, which
 * the button at the row's end opens under it. They start from the date in the field, or from this
 * month while there is none.
 *
 * [onWhole] is called when typing has made a whole date, for the cursor to go on.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpiryField(
    digits: String,
    onChange: (String) -> Unit,
    onWhole: () -> Unit,
    focus: FocusRequester,
    error: String? = null,
) {
    var rolling by remember { mutableStateOf(false) }
    // They would stay behind the keyboard of the next field, and push that one under it.
    val typing = WindowInsets.isImeVisible
    LaunchedEffect(typing) { if (typing) rolling = false }
    val now = remember { YearMonth.now() }
    val month = digits.take(2).toIntOrNull()?.takeIf { it in Months } ?: now.monthValue
    val year = digits.drop(2).takeIf { it.length == 2 }?.toInt() ?: (now.year % 100)
    val cursor = LocalFocusManager.current
    CardField(
        null,
        "Expiry",
        digits,
        { typed ->
            val kept = CardNumber.expiryDigits(typed)
            onChange(kept)
            // A year of 20 may be the start of 2028, whose last digits belong here too.
            if (kept != digits && CardNumber.isExpiry(kept) && !kept.endsWith("20")) onWhole()
        },
        Modifier.onFocusChanged { if (it.hasFocus) rolling = false },
        input = FieldInput.Date,
        placeholder = "MM/YY",
        transform = ExpiryGrouping,
        error = error ?: digits.take(2).takeIf { it.length == 2 && it.toInt() !in Months }?.let { "There is no month $it." },
        focus = focus,
        trailing = {
            IconAction(
                Glyphs.CALENDAR,
                if (rolling) "Close the month and year" else "Choose the month and year",
                onClick = {
                    cursor.clearFocus()
                    rolling = !rolling
                    // What the rollers stand at is the date, also for whoever has nothing to turn.
                    if (rolling) onChange(printed(month) + printed(year))
                },
                size = Metrics.Size.GLYPH_INLINE,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
    ) {
        if (rolling) MonthAndYear(month, year, onChange)
    }
}

/** The field follows each turn of them. */
@Composable
private fun MonthAndYear(month: Int, year: Int, onChange: (String) -> Unit) {
    Column(Modifier.padding(horizontal = Metrics.Space.M.dp)) {
        Row {
            RollerName("Month")
            RollerName("Year")
        }
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(ChosenRowHeight)
                    .background(MaterialTheme.colorScheme.secondaryContainer, FieldShape),
            )
            Row {
                Roller(Months, month) { onChange(printed(it) + printed(year)) }
                Roller(Years, year) { onChange(printed(month) + printed(it)) }
            }
        }
    }
}

/** Written over the roller, because the platform's has no name of its own for a screen reader. */
@Composable
private fun RowScope.RollerName(name: String) {
    Text(
        name,
        Modifier.weight(1f),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun RowScope.Roller(values: IntRange, value: Int, onTurn: (Int) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface.toArgb()
    val size = with(LocalDensity.current) { MaterialTheme.typography.titleLarge.fontSize.toPx() }
    AndroidView(
        factory = { context ->
            NumberPicker(context).apply {
                minValue = values.first
                maxValue = values.last
                displayedValues = values.map(::printed).toTypedArray()
                // Turned, not typed into: the field above is where a date is typed.
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                // The band behind both rollers marks the chosen row instead.
                selectionDividerHeight = 0
            }
        },
        modifier = Modifier.weight(1f),
        update = {
            it.textColor = ink
            it.textSize = size
            it.value = value
            it.setOnValueChangedListener { _, _, turned -> onTurn(turned) }
        },
    )
}

/** As a card prints a month, and the last two digits of a year. */
private fun printed(value: Int) = value.toString().padStart(2, '0')

private val Months = 1..12
private val Years = 0..99

/** How far apart the platform keeps the two lines around a roller's chosen value. */
private val ChosenRowHeight = 48.dp
