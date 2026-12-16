package com.smith.fcauto.input

import com.smith.fcauto.AutoTouchService

class AccessibilityBackend : InputBackend {

    override val name = "accessibility"

    private val svc get() = AutoTouchService.instance

    override fun tap(x: Float, y: Float) {
        svc?.tap(x, y)
    }

    override fun hold(x: Float, y: Float, ms: Long) {
        svc?.hold(x, y, ms)
    }

    override fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        svc?.swipe(x1, y1, x2, y2, ms)
    }
}
