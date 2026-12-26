package com.passmanager.desktop.safe.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The one line the safe says: something that was refused, or something that was done and is worth
 * saying. The next thing asked of the safe clears it. One for the whole safe, because a save
 * refused by a replaced vault is read on the lock screen it leads to.
 */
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
