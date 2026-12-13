package com.swordfish.libretrodroid.session

data class InitialState(
    val data: ByteArray,
    val diskIndex: Int = 0,
    val restoreDelayMillis: Long = 0
)
