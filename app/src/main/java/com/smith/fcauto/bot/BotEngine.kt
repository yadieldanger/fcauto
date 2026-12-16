package com.smith.fcauto.bot

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.smith.fcauto.Fsm
import com.smith.fcauto.OverlayService
import com.smith.fcauto.input.AccessibilityBackend
import com.smith.fcauto.input.InputBackend
import com.smith.fcauto.perception.MatchState
import com.smith.fcauto.perception.PerceptionLoop

class BotEngine(ctx: Context) {

    companion object {
        @Volatile var instance: BotEngine? = null
    }

    private val app = ctx.applicationContext
    private val input: InputBackend = AccessibilityBackend()
    private val joy = JoyDriver()
    private val policy = Policy(app, input, joy)
    private val menu = MenuFsm(app, input)
    private val main = Handler(Looper.getMainLooper())

    private var loop: PerceptionLoop? = null
    private var lastFrame = 0L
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

        menu.tick(frame, st.players.size)

        if (Fsm.screen == "match" && Fsm.autoEnabled) {
            policy.tick(st)
        } else {
            joy.release()
            policy.reset()
        }

        Fsm.status = when {
            !Fsm.autoEnabled -> "manual"
            Fsm.screen == "match" -> "auto · ${policy.mode}"
            else -> "auto · lobby"
        }

        main.post { OverlayService.instance?.render(st, Fsm.status) }
    }
}
