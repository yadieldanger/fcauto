package com.smith.fcauto.perception

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class BallFix(
    val x: Float,
    val y: Float,
    val conf: Float,
    val fresh: Boolean,
    val vx: Float = 0f,
    val vy: Float = 0f,
    val r: Float = 0f,
    val source: String = "yolo"
)

/**
 * Tracker del balón independiente de la resolución y del FPS.
 *
 * La velocidad se guarda en px/s y el gate se calcula como fracción de la
 * altura de pantalla más el desplazamiento esperado. Si el detector falla unos
 * cientos de ms, se extrapola; si el balón desaparece más tiempo, se suelta.
 */
class BallTracker(
    private val gateFrac: Float = 0.07f,
    private val maxMissMs: Long = 550L
) {

    private var x = 0f
    private var y = 0f
    private var vx = 0f
    private var vy = 0f
    private var r = 0f
    private var seen = false
    private var lastSeen = 0L
    private var lastT = 0L
    private var measX = 0f
    private var measY = 0f
    private var measT = 0L

    fun reset() {
        seen = false
        vx = 0f
        vy = 0f
        r = 0f
    }

    fun update(
        dets: List<Det>,
        width: Int,
        height: Int,
        tMs: Long,
        fallback: ((BallFix) -> Det?)? = null
    ): BallFix? {
        val balls = dets.filter { it.cls == ObjClass.BALL }

        if (!seen) {
            val first = balls.maxByOrNull { it.score } ?: return null
            x = first.cx
            y = first.cy
            measX = x
            measY = y
            measT = tMs
            r = max(first.w, first.h) * 0.5f
            vx = 0f
            vy = 0f
            seen = true
            lastSeen = tMs
            lastT = tMs
            return BallFix(x, y, first.score, true, 0f, 0f, r, "yolo")
        }

        val dtMs = (tMs - lastT).coerceIn(8L, 400L)
        lastT = tMs
        val dt = dtMs / 1000f
        val predX = x + vx * dt
        val predY = y + vy * dt
        val speed = hypot(vx.toDouble(), vy.toDouble()).toFloat()
        val gate = (height * gateFrac + speed * dt * 0.55f).coerceIn(height * 0.035f, height * 0.24f)

        val best = balls
            .minByOrNull { hypot((it.cx - predX).toDouble(), (it.cy - predY).toDouble()) }
            ?.takeIf { hypot((it.cx - predX).toDouble(), (it.cy - predY).toDouble()) <= gate }

        if (best != null) {
            accept(best.cx, best.cy, best.score, best.w, best.h, tMs, "yolo")
            return BallFix(x, y, best.score, true, vx, vy, r, "yolo")
        }

        val hint = BallFix(predX, predY, 0f, false, vx, vy, r, "predicted")
        val spot = fallback?.invoke(hint)
        if (spot != null) {
            // El spotter es menos confiable: corrige lento para no saltar a una línea blanca.
            accept(spot.cx, spot.cy, spot.score, spot.w, spot.h, tMs, "spotter", slow = true)
            return BallFix(x, y, spot.score, true, vx, vy, r, "spotter")
        }

        val age = tMs - lastSeen
        if (age <= maxMissMs) {
            x = predX.coerceIn(0f, width.toFloat())
            y = predY.coerceIn(0f, height.toFloat())
            // Sin medición, la velocidad decae para no dispararse al borde.
            vx *= 0.92f
            vy *= 0.92f
            return BallFix(x, y, 0f, false, vx, vy, r, "predicted")
        }

        seen = false
        vx = 0f
        vy = 0f
        return null
    }

    private fun accept(
        nx: Float, ny: Float, score: Float, bw: Float, bh: Float,
        tMs: Long, source: String, slow: Boolean = false
    ) {
        val measDt = ((tMs - measT).coerceAtLeast(8L)) / 1000f
        val nvx = ((nx - measX) / measDt).coerceIn(-4000f, 4000f)
        val nvy = ((ny - measY) / measDt).coerceIn(-4000f, 4000f)
        val k = if (slow) 0.18f else 0.45f
        vx = vx * (1f - k) + nvx * k
        vy = vy * (1f - k) + nvy * k
        val cap = 3600f
        val sp = hypot(vx.toDouble(), vy.toDouble()).toFloat()
        if (sp > cap) {
            vx = vx / sp * cap
            vy = vy / sp * cap
        }
        x = nx
        y = ny
        measX = nx
        measY = ny
        measT = tMs
        r = max(bw, bh) * 0.5f
        lastSeen = tMs
        if (source == "yolo") {
            // La confianza del detector ya viene en score; el consumidor la usa para debug.
        }
    }

    /** Predicción corta para el lazo de control, sin tocar el estado. */
    fun predict(tMs: Long, width: Int, height: Int): BallFix? {
        if (!seen) return null
        val dt = min((tMs - lastT).coerceAtLeast(0L), 250L) / 1000f
        val px = (x + vx * dt).coerceIn(0f, width.toFloat())
        val py = (y + vy * dt).coerceIn(0f, height.toFloat())
        return BallFix(px, py, 0f, false, vx, vy, r, "control")
    }
}
