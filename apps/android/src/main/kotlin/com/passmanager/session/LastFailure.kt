package com.passmanager.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One for the whole application: a save refused in one screen may be said on the lock screen it leads to. */
class LastFailure {
    var message by mutableStateOf<String?>(null)
        private set

    /** Only ever goes up: the same sentence twice has to shake the screen twice. */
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
