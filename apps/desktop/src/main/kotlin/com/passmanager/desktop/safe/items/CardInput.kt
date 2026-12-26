package com.passmanager.desktop.safe.items

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.passmanager.desktop.ui.components.PanelField
import com.passmanager.domain.item.CardNumber

/** A card number, drawn in the groups it is printed in. */
internal val CardGroups: VisualTransformation = Grouped(CardNumber::spaced)

private val ExpirySlash = Grouped { if (it.length <= 2) it else it.take(2) + "/" + it.drop(2) }

/**
 * Digits drawn with what is printed between them, which is never part of the value. A value that
 * is not all digits, as an entry from before this may hold, is drawn as it is.
 */
private class Grouped(private val draw: (String) -> String) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (!text.all(Char::isDigit)) return TransformedText(text, OffsetMapping.Identity)
        val drawn = draw(text.text)
        val places = drawn.indices.filter { drawn[it].isDigit() } + drawn.length
        return TransformedText(
            AnnotatedString(drawn),
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = places[offset]
                override fun transformedToOriginal(offset: Int) = places.count { it < offset }
            },
        )
    }
}

/** A card's expiry: typed or pasted the way it is written, held as four digits, drawn as MM/YY. */
@Composable
internal fun ExpiryField(
    value: String,
    onValueChange: (String) -> Unit,
    /** Whether a save was refused for it. Until then an unfinished date is only being typed. */
    refused: Boolean,
    focusRequester: FocusRequester,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    val problem = when {
        value.length >= 2 && !CardNumber.isExpiry(value.take(2) + "00") -> "The month is 01 to 12."
        refused && !isExpiryOrNone(value) -> "Month and year, like 12/28."
        else -> null
    }
    PanelField(
        "Expiry",
        value,
        { typed ->
            val next = expiryTyped(typed, value)
            onValueChange(next)
            // After 20 the field waits: it may be the start of 2028.
            val whole = CardNumber.isExpiry(next) && !next.endsWith(Century)
            if (whole && next != value && typed.length > value.length) focus.moveFocus(FocusDirection.Next)
        },
        modifier,
        supporting = problem,
        error = problem != null,
        onSubmit = onSubmit,
        placeholder = "MM/YY",
        focusRequester = focusRequester,
        drawnAs = ExpirySlash,
    )
}

/** A card may have no expiry; one that has it has all of it. */
internal fun isExpiryOrNone(value: String): Boolean = value.isEmpty() || CardNumber.isExpiry(value)

/**
 * The digits the field holds after [typed] took the place of [before]: the month's two, then the
 * year's. A month of one digit gets its zero, and a year of four loses its century once it is whole.
 */
private fun expiryTyped(typed: String, before: String): String {
    val digits = typed.filter(Char::isDigit)
    // Taking a digit away leaves what is left alone, or the zero would come back as it is deleted.
    if (typed.length < before.length && typed == digits) return digits
    val shortMonth = digits.firstOrNull() in '2'..'9' || typed.getOrNull(1)?.isDigit() == false
    val all = if (shortMonth) "0$digits" else digits
    val year = all.drop(2)
    return all.take(2) + when {
        !year.startsWith(Century) -> year.take(2)
        year.length < 4 -> year
        else -> year.substring(2, 4)
    }
}

private const val Century = "20"
