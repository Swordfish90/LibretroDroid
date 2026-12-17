package com.swordfish.libretrodroid.session

sealed interface SessionState {
    data object Initializing : SessionState
    data object Ready : SessionState
    data class Failed(val error: Throwable) : SessionState
    data object Closed : SessionState
}
