package com.passmanager.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * What just failed, in a sentence written for the owner. One for the whole application: a
 * save refused because the vault was replaced is said on the lock screen it leads to, so the
 * sentence cannot belong to the screen that failed.
 */
class LastFailure {
    var message by mutableStateOf<String?>(null)
        private set

    /**
     * How many times something has been refused. Only ever increases: the same sentence
     * arriving twice — a passphrase typed wrongly twice — has to shake the screen twice.
     */
    var count by mutableIntStateOf(0)
        private set

    fun say(sentence: String) {
        message = sentence
        count++
    }

    fun clear() {
        message = null
    }
}
