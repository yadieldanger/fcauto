package com.smith.fcauto.bot

import android.os.SystemClock

/**
 * Lazo de control independiente de la inferencia. Corre a 20 Hz y usa el
 * último MatchState con el balón extrapolado por velocidad; así el joystick
 * cambia de dirección aunque YOLO tarde 150-200 ms en un Redmi.
 */
class ControlLoop(
    private val periodMs: Long = 50L,
    private val onTick: () -> Unit
) {
    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread({
            while (running) {
                val t0 = SystemClock.uptimeMillis()
                runCatching { onTick() }
                val spent = SystemClock.uptimeMillis() - t0
                val rest = periodMs - spent
                if (rest > 0L) SystemClock.sleep(rest) else Thread.yield()
            }
        }, "fc-control").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }
}
