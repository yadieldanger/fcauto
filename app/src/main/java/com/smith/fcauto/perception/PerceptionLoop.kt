package com.smith.fcauto.perception

import android.content.Context
import android.graphics.Bitmap
import com.smith.fcauto.Fsm

class PerceptionLoop(private val ctx: Context, private val onState: (Bitmap, MatchState) -> Unit) {

    @Volatile private var pending: Bitmap? = null
    @Volatile private var running = true
    private val perception by lazy { Perception(ctx) }

    private val worker = Thread({ run() }, "fc-percept").apply {
        isDaemon = true
        start()
    }

    fun offer(frame: Bitmap) {
        pending = frame
    }

    fun stop() {
        running = false
    }

    private fun run() {
        while (running) {
            val f = pending
            if (f == null) {
                Thread.sleep(4)
                continue
            }
            pending = null
            try {
                onState(f, perception.process(f))
            } catch (e: Exception) {
                Fsm.status = "error: ${e.javaClass.simpleName}"
                Thread.sleep(500)
            }
        }
    }
}
