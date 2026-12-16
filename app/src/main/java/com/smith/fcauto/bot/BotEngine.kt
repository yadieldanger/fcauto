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
    private val control = ControlLoop(50L) { controlTick() }

    private var loop: PerceptionLoop? = null
    private var lastFrame = 0L
    private var lastHealthCheck = 0L
    private var fps = 0f

    @Volatile private var latestState: MatchState? = null
    @Volatile private var latestAt = 0L

    fun start() {
        if (loop != null) return
        instance = this
        loop = PerceptionLoop(app) { frame, st -> onState(frame, st) }
        control.start()
    }

    fun stop() {
        control.stop()
        loop?.stop()
        loop = null
        latestState = null
        joy.release()
        policy.reset()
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
        latestState = st
        latestAt = now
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

        val ds = if (com.smith.fcauto.dataset.DatasetRecorder.enabled)
            " · dataset ${com.smith.fcauto.dataset.DatasetRecorder.count}" else ""
        Fsm.status = when {
            !Fsm.autoEnabled && CaptureService.warning != null -> "pausado"
            !Fsm.autoEnabled -> "manual"
            Fsm.screen == "match" -> "auto · ${policy.mode}"
            Fsm.screen == "paused" -> "auto · pausado por plantilla"
            else -> "auto · lobby"
        } + ds

        main.post { OverlayService.instance?.render(st, Fsm.status) }
    }

    /**
     * Tick de control a 20 Hz. La percepción puede ir a 5-10 FPS en un Redmi;
     * acá se extrapola el balón unos ms y se recalcula la dirección del
     * joystick, los disparos y los quites con el estado más reciente.
     */
    private fun controlTick() {
        val st = latestState
        val now = SystemClock.uptimeMillis()
        if (!Fsm.autoEnabled || Fsm.screen != "match" || st == null || now - latestAt > 650L) {
            if (policy.mode != "idle") policy.reset()
            return
        }
        val dtSec = (now - st.tMs).coerceIn(0L, 300L) / 1000f
        val ball = st.ball?.let { b ->
            b.copy(
                x = (b.x + b.vx * dtSec).coerceIn(0f, st.w.toFloat()),
                y = (b.y + b.vy * dtSec).coerceIn(0f, st.h.toFloat())
            )
        }
        try {
            policy.tick(st.copy(tMs = now, ball = ball))
        } catch (t: Throwable) {
            Fsm.status = "error control: ${t.javaClass.simpleName}"
            policy.reset()
        }
    }
}
