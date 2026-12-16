package com.smith.fcauto.bot

import com.smith.fcauto.AutoTouchService

/**
 * Joystick continuo por accesibilidad: un solo dedo virtual que nunca se
 * levanta mientras la política siga llamando a move().
 */
class JoyDriver {

    private var active = false

    fun move(cx: Float, cy: Float, tx: Float, ty: Float) {
        val svc = AutoTouchService.instance ?: return
        svc.joySteer(cx, cy, tx, ty)
        active = true
    }

    fun release() {
        if (!active) return
        AutoTouchService.instance?.joyEnd()
        active = false
    }
}
