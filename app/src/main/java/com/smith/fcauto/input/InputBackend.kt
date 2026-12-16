package com.smith.fcauto.input

interface InputBackend {
    val name: String
    fun tap(x: Float, y: Float)
    fun hold(x: Float, y: Float, ms: Long)
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long = 160L)
}
