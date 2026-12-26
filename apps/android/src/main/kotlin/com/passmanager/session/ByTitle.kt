package com.passmanager.session

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import com.passmanager.domain.item.VaultItem

/** By title in the alphabet of the phone's language (R-FLOW-15), with "Scan 9" before "Scan 12". */
internal fun List<VaultItem>.byTitle(): List<VaultItem> {
    val alphabet = Collator.getInstance()
    (alphabet as? RuleBasedCollator)?.numericCollation = true
    return map { alphabet.getCollationKey(it.payload.title.trim()) to it }.sortedBy { it.first }.map { it.second }
}
