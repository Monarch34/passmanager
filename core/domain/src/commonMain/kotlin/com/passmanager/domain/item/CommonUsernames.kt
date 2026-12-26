package com.passmanager.domain.item

/** The usernames the logins among these use most, the most used first, at most [count] (R-FLOW-22). */
public fun List<VaultItem>.commonUsernames(count: Int): List<String> =
    mapNotNull { (it.payload as? ItemPayload.Login)?.username?.trim() }
        .filter { it.isNotEmpty() }
        .groupingBy { it }.eachCount().entries
        .sortedByDescending { it.value }.take(count).map { it.key }
