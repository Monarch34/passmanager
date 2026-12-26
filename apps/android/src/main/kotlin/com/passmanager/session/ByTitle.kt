package com.passmanager.session

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import com.passmanager.domain.item.VaultItem

/**
 * The order entries are listed in wherever they are: by title, in the alphabet of the phone's
 * language (R-FLOW-15). Each title's place in it is worked out once here, not at every comparison.
 * A number is counted, so that "Scan 9" comes before "Scan 12".
 */
internal fun List<VaultItem>.byTitle(): List<VaultItem> {
    val alphabet = Collator.getInstance()
    (alphabet as? RuleBasedCollator)?.numericCollation = true
    return map { alphabet.getCollationKey(it.payload.title.trim()) to it }.sortedBy { it.first }.map { it.second }
}
