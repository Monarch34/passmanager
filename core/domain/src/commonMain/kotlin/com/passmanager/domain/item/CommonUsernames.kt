package com.passmanager.domain.item

/** The most used first (R-FLOW-22). */
public fun List<VaultItem>.commonUsernames(count: Int): List<String> =
    mapNotNull { (it.payload as? ItemPayload.Login)?.username?.trim() }
        .filter { it.isNotEmpty() }
        .groupingBy { it }.eachCount().entries
        .sortedByDescending { it.value }.take(count).map { it.key }
