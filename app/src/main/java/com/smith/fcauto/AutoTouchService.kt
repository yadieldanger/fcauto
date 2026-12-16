package com.smith.fcauto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class AutoTouchService : AccessibilityService() {

    companion object {
        @Volatile var instance: AutoTouchService? = null
        private const val SEG_MS = 120L
    }

    private var joyStroke: GestureDescription.StrokeDescription? = null
    private var fingerX = 0f
    private var fingerY = 0f

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    fun tap(x: Float, y: Float, holdMs: Long = 40L) {
        val p = Path().apply { moveTo(x, y) }
        dispatch(p, holdMs)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long = 160L) {
        val p = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        dispatch(p, ms)
    }

    /**
     * Joystick continuo: el dedo nunca se levanta entre llamadas.
     * Cada segmento dura SEG_MS; si no llega la continuación, el dedo se suelta solo.
     */
    fun joyBegin(x: Float, y: Float) {
        fingerX = x
        fingerY = y
        val p = Path().apply { moveTo(x, y); lineTo(x + 0.5f, y) }
        val s = GestureDescription.StrokeDescription(p, 0, SEG_MS, true)
        joyStroke = s
        runCatching { dispatchGesture(GestureDescription.Builder().addStroke(s).build(), null, null) }
        fingerX = x + 0.5f
    }

    fun joyMove(tx: Float, ty: Float) {
        val prev = joyStroke ?: return
        val p = Path().apply { moveTo(fingerX, fingerY); lineTo(tx, ty) }
        val s = runCatching { prev.continueStroke(p, 0, SEG_MS, true) }.getOrNull() ?: return
        joyStroke = s
        fingerX = tx
        fingerY = ty
        runCatching { dispatchGesture(GestureDescription.Builder().addStroke(s).build(), null, null) }
    }

    fun joyEnd() {
        val prev = joyStroke ?: return
        val p = Path().apply { moveTo(fingerX, fingerY); lineTo(fingerX, fingerY) }
        val s = runCatching { prev.continueStroke(p, 0, 30, false) }.getOrNull()
        if (s != null) {
            runCatching { dispatchGesture(GestureDescription.Builder().addStroke(s).build(), null, null) }
        }
        joyStroke = null
    }

    private fun dispatch(path: Path, ms: Long) {
        val stroke = GestureDescription.StrokeDescription(path, 0, ms.coerceAtLeast(1L))
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}
}
