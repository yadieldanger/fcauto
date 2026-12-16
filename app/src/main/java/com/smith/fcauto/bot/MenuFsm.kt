package com.smith.fcauto.bot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import com.smith.fcauto.Fsm
import com.smith.fcauto.input.InputBackend
import com.smith.fcauto.perception.Template
import com.smith.fcauto.perception.TemplateMatcher

/**
 * Navegación de menús por plantillas. Las plantillas son opcionales:
 * si no existen, el bot igual detecta el partido por cantidad de jugadores.
 * assets/tpl/lobby.png, assets/tpl/result.png
 */
class MenuFsm(private val ctx: Context, private val input: InputBackend) {

    private class Rule(
        val name: String,
        val tpl: Template?,
        val tapX: Float,
        val tapY: Float,
        val cooldown: Long
    ) {
        var lastTap = 0L
    }

    private val matcher = TemplateMatcher()
    private val rules = ArrayList<Rule>()
    private var lastScan = 0L

    init {
        add("lobby", 0.50f, 0.86f, 4000L)
        add("result", 0.50f, 0.92f, 4000L)
    }

    private fun add(name: String, tx: Float, ty: Float, cd: Long) {
        val tpl = runCatching {
            ctx.assets.open("tpl/$name.png").use { BitmapFactory.decodeStream(it) }
        }.getOrNull()?.let { matcher.template(it) }
        rules += Rule(name, tpl, tx, ty, cd)
    }

    fun tick(frame: Bitmap, players: Int) {
        Fsm.screen = if (players >= 6) "match" else "lobby"

        if (!Fsm.autoEnabled || Fsm.screen != "lobby") return
        if (rules.none { it.tpl != null }) return

        val now = SystemClock.uptimeMillis()
        if (now - lastScan < 300L) return
        lastScan = now

        val gray = matcher.frame(frame)
        for (r in rules) {
            val tpl = r.tpl ?: continue
            if (matcher.score(gray, tpl) < 0.82f) continue
            if (now - r.lastTap < r.cooldown) return
            r.lastTap = now
            input.tap(r.tapX * frame.width, r.tapY * frame.height)
            return
        }
    }
}
