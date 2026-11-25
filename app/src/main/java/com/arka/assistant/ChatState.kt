package com.arka.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Shared between the chat screen and the background voice service. */
object ChatState {
    val messages = mutableStateListOf(Msg("assistant", "Yo! I'm Arka. Finally you built me. What's up?"))
    var listening by mutableStateOf(false)
    var orb by mutableStateOf(OrbState.IDLE)
    var caption by mutableStateOf("")
    @Volatile var appVisible = false
}
