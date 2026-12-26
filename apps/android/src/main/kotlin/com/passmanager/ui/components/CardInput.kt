package com.passmanager.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.Iban

/** Drawn in the card's printed groups; the value stays digits only, and no space is ever stored. */
object CardGrouping : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        group(text.text, CardNumber.groups(text.text), separator = " ")
}

/** Four digits drawn as MM/YY; the value has no slash. */
object ExpiryGrouping : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val d = text.text
        return group(d, if (d.length < 2) listOf(d) else listOf(d.take(2), d.drop(2)), separator = "/")
    }
}

object IbanGrouping : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val drawn = Iban.spaced(text.text)
        return if (drawn == text.text) TransformedText(text, OffsetMapping.Identity) else group(text.text, drawn.split(" "), " ")
    }
}

/** Lays [groups] out with [separator] between them and maps the cursor both ways. */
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
                var best = 0
                for (i in toShown.indices) if (toShown[i] <= wanted) best = i
                return best
            }
        },
    )
}
