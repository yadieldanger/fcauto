package com.smith.fcauto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs
import kotlin.math.max

/**
 * Input por accesibilidad.
 *
 * El joystick no se maneja con un tick propio: cada segmento continuo se
 * encadena en el callback onCompleted del anterior. El dedo virtual queda
 * apoyado entre gestos (willContinue = true), así que un frame lento de
 * HyperOS no corta el arrastre. Si el sistema cancela el gesto (un toque real,
 * un tap de tiro, el usuario tocando la pantalla), el próximo steer arranca
 * uno nuevo desde el centro.
 */
class AutoTouchService : AccessibilityService() {

    companion object {
        @Volatile var instance: AutoTouchService? = null

        private const val SEG_MS = 100L          // duración de cada segmento del joystick
        private const val ONESHOT_PAD_MS = 40L   // margen tras un tap/swipe antes de retomar
        private const val END_MS = 40L
    }

    private val main = Handler(Looper.getMainLooper())

    private var token = 0
    private var stroke: GestureDescription.StrokeDescription? = null
    private var fingerX = 0f
    private var fingerY = 0f
    private var targetX = 0f
    private var targetY = 0f
    private var busyUntil = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        resetJoy()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        resetJoy()
        super.onDestroy()
    }

    fun tap(x: Float, y: Float, holdMs: Long = 40L) {
        main.post {
            val p = Path().apply { moveTo(x, y) }
            if (stroke != null) combinedAction(p, holdMs) else oneShot(p, holdMs)
        }
    }

    /**
     * Pulsación larga (sprint). Si el joystick está apoyado, se inyecta un
     * gesto de dos dedos: joystick + botón a la vez. Así el sprint no cancela
     * el arrastre, que es lo que pasaba con dos dispatchGesture separados.
     */
    fun hold(x: Float, y: Float, ms: Long) {
        main.post {
            val p = Path().apply { moveTo(x, y) }
            if (stroke != null) combinedAction(p, ms) else oneShot(p, ms)
        }
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long = 160L) {
        main.post {
            val p = Path().apply {
                moveTo(x1, y1)
                lineTo(x2, y2)
            }
            if (stroke != null) combinedAction(p, ms) else oneShot(p, ms)
        }
    }

    /**
     * Mantiene el dedo del joystick apuntando de (cx,cy) hacia (tx,ty).
     * Si ya hay un trazo continuo solo actualiza el destino; el encadenado
     * por callback se encarga del siguiente segmento.
     */
    fun joySteer(cx: Float, cy: Float, tx: Float, ty: Float) {
        main.post {
            if (SystemClock.uptimeMillis() < busyUntil) return@post
            val current = stroke
            if (current == null) {
                begin(cx, cy, tx, ty)
            } else {
                targetX = tx
                targetY = ty
            }
        }
    }

    fun joyEnd() {
        main.post {
            val current = stroke
            stroke = null
            token++
            if (current == null) return@post
            val p = Path().apply {
                moveTo(fingerX, fingerY)
                lineTo(fingerX + 0.01f, fingerY)
            }
            val end = runCatching { current.continueStroke(p, 0, END_MS, false) }.getOrNull() ?: return@post
            runCatching {
                dispatchGesture(GestureDescription.Builder().addStroke(end).build(), null, null)
            }
        }
    }

    private fun begin(cx: Float, cy: Float, tx: Float, ty: Float) {
        val gen = ++token
        fingerX = cx
        fingerY = cy
        targetX = tx
        targetY = ty

        var ex = tx
        var ey = ty
        if (abs(ex - cx) < 0.25f && abs(ey - cy) < 0.25f) {
            ex = cx + 0.5f
            ey = cy
        }
        val p = Path().apply {
            moveTo(cx, cy)
            lineTo(ex, ey)
        }
        val s = GestureDescription.StrokeDescription(p, 0, SEG_MS, true)
        stroke = s
        fingerX = ex
        fingerY = ey

        val ok = runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(s).build(), callback(gen), main)
        }.getOrDefault(false)
        if (!ok && token == gen) stroke = null
    }

    private fun next(gen: Int) {
        if (gen != token) return
        val prev = stroke ?: return
        val fx = fingerX
        val fy = fingerY
        var tx = targetX
        var ty = targetY

        // Mismo destino: micro-desplazamiento para que el trazo no sea de longitud cero.
        if (abs(tx - fx) < 0.25f && abs(ty - fy) < 0.25f) {
            tx = fx - 0.5f
            ty = fy
        }

        val p = Path().apply {
            moveTo(fx, fy)
            lineTo(tx, ty)
        }
        val s = runCatching { prev.continueStroke(p, 0, SEG_MS, true) }.getOrNull()
        if (s == null) {
            stroke = null
            return
        }
        stroke = s
        fingerX = tx
        fingerY = ty

        val ok = runCatching {
            dispatchGesture(GestureDescription.Builder().addStroke(s).build(), callback(gen), main)
        }.getOrDefault(false)
        if (!ok) stroke = null
    }

    private fun callback(gen: Int) = object : GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) {
            if (gen == token) next(gen)
        }

        override fun onCancelled(gestureDescription: GestureDescription?) {
            if (gen == token) stroke = null
        }
    }

    /**
     * Gesto combinado de dos dedos: el primer dedo mantiene el joystick en su
     * destino actual y el segundo toca/arrastra el botón indicado. El botón
     * puede ser tap, swipe de tiro o hold de sprint. Al terminar, el callback
     * encadena el siguiente segmento del joystick.
     */
    private fun combinedAction(action: Path, ms: Long) {
        val gen = ++token
        val holdMs = max(1L, ms)
        val joyDur = max(SEG_MS, holdMs + 60L)

        val jx = targetX
        val jy = targetY
        val jp = Path().apply {
            moveTo(jx, jy)
            lineTo(jx + 0.5f, jy)
        }
        val js = GestureDescription.StrokeDescription(jp, 0, joyDur, true)
        val bs = GestureDescription.StrokeDescription(action, 0, holdMs)

        stroke = js
        fingerX = jx + 0.5f
        fingerY = jy
        busyUntil = 0L

        val ok = runCatching {
            dispatchGesture(
                GestureDescription.Builder().addStroke(js).addStroke(bs).build(),
                callback(gen),
                main
            )
        }.getOrDefault(false)
        if (!ok && token == gen) stroke = null
    }

    private fun oneShot(path: Path, ms: Long) {
        // Cualquier gesto nuevo cancela el trazo continuo en el inyector del sistema.
        token++
        stroke = null
        val dur = max(1L, ms)
        busyUntil = max(busyUntil, SystemClock.uptimeMillis() + dur + ONESHOT_PAD_MS)
        runCatching {
            dispatchGesture(
                GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0, dur))
                    .build(),
                null,
                null
            )
        }
    }

    private fun resetJoy() {
        token++
        stroke = null
        busyUntil = 0L
    }
}
