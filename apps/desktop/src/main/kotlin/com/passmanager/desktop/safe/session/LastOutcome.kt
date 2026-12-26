package com.passmanager.desktop.safe.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One for the whole safe: a save refused because the vault was replaced is read on the lock screen it leads to. */
class LastOutcome {
    var failure by mutableStateOf<String?>(null)
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    fun refuse(sentence: String) {
        notice = null
        failure = sentence
    }

    fun tell(sentence: String) {
        failure = null
        notice = sentence
    }

    fun clear() {
        failure = null
        notice = null
    }
}
