package com.passmanager.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.Iban

/**
 * Card digits, drawn in the groups they are printed in while they are typed.
 *
 * The field's value stays digits and only digits. The separators exist for the length of a draw
 * and are never stored, which is what lets a number regroup itself the instant its first digit
 * says it is an Amex, and what keeps the vault free of one version of one application's idea of
 * where the spaces go.
 */
object CardGrouping : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        group(text.text, CardNumber.groups(text.text), separator = " ")
}

/** The same, for an expiry: four digits drawn as MM/YY, the slash as soon as the month is whole. */
object ExpiryGrouping : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val d = text.text
        return group(d, if (d.length < 2) listOf(d) else listOf(d.take(2), d.drop(2)), separator = "/")
    }
}

/** An account number, in fours when it is an IBAN. The value keeps no spaces it was not typed with. */
object IbanGrouping : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val drawn = Iban.spaced(text.text)
        return if (drawn == text.text) TransformedText(text, OffsetMapping.Identity) else group(text.text, drawn.split(" "), " ")
    }
}

/**
 * Lays [groups] out with [separator] between them and maps the cursor both ways.
 *
 * The mapping is built rather than calculated from a formula, because the formula differs per
 * card — four fours, or 4-6-5 — and a cursor that lands one character out is the kind of fault
 * that is only ever found by somebody editing the middle of their own card number.
 */
private fun group(digits: String, groups: List<String>, separator: String): TransformedText {
    val shown = groups.joinToString(separator)
    val toShown = IntArray(digits.length + 1)
    var at = 0
    var out = 0
    groups.forEachIndexed { index, chunk ->
        if (index > 0) out += separator.length
        repeat(chunk.length) {
            if (at < toShown.size) toShown[at] = out
            at++
            out++
        }
    }
    if (at < toShown.size) toShown[at] = out

    return TransformedText(
        AnnotatedString(shown),
        object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                toShown[offset.coerceIn(0, digits.length)]

            override fun transformedToOriginal(offset: Int): Int {
                val wanted = offset.coerceIn(0, shown.length)
                // The last original position whose drawn position has not passed the cursor.
                var best = 0
                for (i in toShown.indices) if (toShown[i] <= wanted) best = i
                return best
            }
        },
    )
}
