package com.smith.fcauto.bot

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.smith.fcauto.AutoTouchService
import com.smith.fcauto.CaptureService
import com.smith.fcauto.Fsm
import com.smith.fcauto.OverlayService
import com.smith.fcauto.input.AccessibilityBackend
import com.smith.fcauto.input.InputBackend
import com.smith.fcauto.perception.MatchState
import com.smith.fcauto.perception.PerceptionLoop

class BotEngine(ctx: Context) {

    companion object {
        @Volatile var instance: BotEngine? = null
        @Volatile var lastState: MatchState? = null
    }

    private val app = ctx.applicationContext
    private val input: InputBackend = AccessibilityBackend()
    private val joy = JoyDriver()
    private val policy = Policy(app, input, joy)
    private val menu = MenuFsm(app, input)
    private val main = Handler(Looper.getMainLooper())

    private var loop: PerceptionLoop? = null
    private var lastFrame = 0L
    private var lastHealthCheck = 0L
    private var fps = 0f

    fun start() {
        if (loop != null) return
        loop = PerceptionLoop(app) { frame, st -> onState(frame, st) }
        instance = this
    }

    fun stop() {
        loop?.stop()
        loop = null
        joy.release()
        instance = null
    }

    /** Corta el joystick sin apagar el hilo (lo usa el monitor de salud al perder permisos). */
    fun dropInput() {
        joy.release()
        policy.reset()
    }

    fun offer(frame: Bitmap) {
        loop?.offer(frame)
    }

    private fun onState(frame: Bitmap, st: MatchState) {
        val now = SystemClock.uptimeMillis()
        if (lastFrame > 0L) {
            fps = 0.9f * fps + 0.1f * (1000f / (now - lastFrame).coerceAtLeast(1L))
        }
        lastFrame = now
        Fsm.fps = fps
        lastState = st

        // HyperOS puede desactivar la accesibilidad en caliente: si se perdió,
        // pausar en vez de fingir que juega.
        if (now - lastHealthCheck >= 500L) {
            lastHealthCheck = now
            if (Fsm.autoEnabled && AutoTouchService.instance == null) {
                Fsm.autoEnabled = false
                dropInput()
            }
        }

        menu.tick(frame, st.players.size)

        if (Fsm.screen == "match" && Fsm.autoEnabled) {
            policy.tick(st)
        } else {
            joy.release()
            policy.reset()
        }

        Fsm.status = when {
            !Fsm.autoEnabled && CaptureService.warning != null -> "pausado"
            !Fsm.autoEnabled -> "manual"
            Fsm.screen == "match" -> "auto · ${policy.mode}"
            else -> "auto · lobby"
        }

        main.post { OverlayService.instance?.render(st, Fsm.status) }
    }
}
