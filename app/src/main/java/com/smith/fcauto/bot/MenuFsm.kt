package com.smith.fcauto.bot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import com.smith.fcauto.Fsm
import com.smith.fcauto.input.InputBackend
import com.smith.fcauto.perception.Template
import com.smith.fcauto.perception.TemplateMatcher
import com.smith.fcauto.templates.TemplateAction
import com.smith.fcauto.templates.TemplateMode
import com.smith.fcauto.templates.TemplateRule
import com.smith.fcauto.templates.TemplateStore

/**
 * Reglas de plantillas creadas por el usuario desde el teléfono.
 *
 * - Modo MENU: se evalúa cuando hay menos de 6 jugadores (lobby, resultado...).
 *   Si coincide y la acción es TAP, toca el centro del recuadro guardado.
 * - Modo MATCH: se evalúa durante el partido para detectar pausa, entretiempo,
 *   repetición, etc. Mientras se vea una plantilla de este modo el bot suelta
 *   el joystick y no juega; si la acción es TAP, pulsa el botón (Reanudar...).
 *
 * También carga las plantillas clásicas de assets/tpl/{lobby,result}.png.
 */
class MenuFsm(private val ctx: Context, private val input: InputBackend) {

    private data class Rule(
        val id: String,
        val name: String,
        val mode: TemplateMode,
        val action: TemplateAction,
        val tpl: Template,
        val tapX: Float,
        val tapY: Float,
        val cooldownMs: Long,
        val threshold: Float
    )

    private val matcher = TemplateMatcher()
    private var rules: List<Rule> = emptyList()
    private var loadedVersion = -1
    private var lastScanMenu = 0L
    private var lastScanMatch = 0L
    private var pausedBy: String? = null
    private val lastTap = HashMap<String, Long>()

    private fun ensureLoaded() {
        val v = TemplateStore.version
        if (v == loadedVersion) return
        loadedVersion = v

        val list = ArrayList<Rule>()
        addAsset(list, "lobby", "Entrar al partido (asset)", TemplateMode.MENU, 0.50f, 0.86f, 4000L)
        addAsset(list, "result", "Continuar resultado (asset)", TemplateMode.MENU, 0.50f, 0.92f, 4000L)

        for (r in TemplateStore.load(ctx)) {
            val bmp = TemplateStore.bitmap(ctx, r.id) ?: continue
            val tpl = runCatching { matcher.template(bmp) }.getOrNull() ?: continue
            bmp.recycle()
            list += Rule(
                id = r.id,
                name = r.name,
                mode = r.mode,
                action = r.action,
                tpl = tpl,
                tapX = r.tapX,
                tapY = r.tapY,
                cooldownMs = r.cooldownMs,
                threshold = r.threshold
            )
        }
        rules = list
    }

    private fun addAsset(
        out: MutableList<Rule>, asset: String, label: String, mode: TemplateMode,
        tx: Float, ty: Float, cooldown: Long
    ) {
        val bmp = runCatching {
            ctx.assets.open("tpl/$asset.png").use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return
        val tpl = runCatching { matcher.template(bmp) }.getOrNull() ?: return
        out += Rule("asset:$asset", label, mode, TemplateAction.TAP, tpl, tx, ty, cooldown, 0.82f)
    }

    /**
     * @return nombre de la plantilla que tiene el bot en pausa durante el partido, o null.
     */
    fun tick(frame: Bitmap, players: Int): String? {
        ensureLoaded()
        val inMatch = players >= 6
        val now = SystemClock.uptimeMillis()

        if (!Fsm.autoEnabled) {
            pausedBy = null
            Fsm.screen = if (inMatch) "match" else "lobby"
            return null
        }

        if (!inMatch) {
            pausedBy = null
            Fsm.screen = "lobby"
            tickMenu(frame, now)
            return null
        }

        Fsm.screen = "match"
        val paused = tickMatch(frame, now)
        if (paused != null) Fsm.screen = "paused"
        return paused
    }

    private fun tickMenu(frame: Bitmap, now: Long) {
        val menuRules = rules.filter { it.mode == TemplateMode.MENU && it.action == TemplateAction.TAP }
        if (menuRules.isEmpty()) return
        if (now - lastScanMenu < 300L) return
        lastScanMenu = now

        val gray = matcher.frame(frame)
        var best: Rule? = null
        var bestScore = 0f
        for (r in menuRules) {
            val s = matcher.score(gray, r.tpl)
            if (s >= r.threshold && s > bestScore) {
                bestScore = s
                best = r
            }
        }
        val r = best ?: return
        val last = lastTap[r.id] ?: 0L
        if (now - last < r.cooldownMs) return
        lastTap[r.id] = now
        input.tap(r.tapX * frame.width, r.tapY * frame.height)
    }

    private fun tickMatch(frame: Bitmap, now: Long): String? {
        val matchRules = rules.filter { it.mode == TemplateMode.MATCH }
        if (matchRules.isEmpty()) {
            pausedBy = null
            return null
        }
        if (now - lastScanMatch < 450L) return pausedBy
        lastScanMatch = now

        val gray = matcher.frame(frame)
        var best: Rule? = null
        var bestScore = 0f
        for (r in matchRules) {
            val s = matcher.score(gray, r.tpl)
            if (s >= r.threshold && s > bestScore) {
                bestScore = s
                best = r
            }
        }
        val r = best
        if (r == null) {
            pausedBy = null
            return null
        }

        pausedBy = r.name
        Fsm.screen = "paused"
        if (r.action == TemplateAction.TAP) {
            val last = lastTap[r.id] ?: 0L
            if (now - last >= r.cooldownMs) {
                lastTap[r.id] = now
                input.tap(r.tapX * frame.width, r.tapY * frame.height)
            }
        }
        return r.name
    }
}
