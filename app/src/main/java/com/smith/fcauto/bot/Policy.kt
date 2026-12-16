package com.smith.fcauto.bot

import android.content.Context
import android.os.SystemClock
import com.smith.fcauto.input.InputBackend
import com.smith.fcauto.perception.MatchState
import com.smith.fcauto.perception.PlayerView
import kotlin.math.hypot

/**
 * Política geométrica. Todo en píxeles de pantalla:
 * el arco rival está arriba (0.5w, 0.055h) y el propio abajo.
 */
class Policy(ctx: Context, private val input: InputBackend, private val joy: JoyDriver) {

    private val c = Controls.load(ctx)

    private var w = 1080f
    private var h = 2400f
    private var lastShot = 0L
    private var lastPass = 0L
    private var lastSprint = 0L

    @Volatile var mode = "idle"
        private set

    fun reset() {
        joy.release()
        mode = "idle"
    }

    fun tick(st: MatchState) {
        w = st.w.toFloat()
        h = st.h.toFloat()

        val ball = st.ball
        if (ball == null) {
            joy.release()
            mode = "no-ball"
            return
        }

        val own = st.players
            .filter { it.team == 0 }
            .minByOrNull { hypot(it.det.cx - ball.x, it.det.cy - ball.y) }

        if (own == null) {
            joy.release()
            mode = "no-team"
            return
        }

        val px = own.det.cx
        val py = own.det.cy
        val dBall = hypot(px - ball.x, py - ball.y)

        if (dBall > h * 0.11f) {
            mode = "chase"
            steer(px, py, ball.x, ball.y)
            return
        }

        val gx = w * 0.5f
        val gy = h * 0.055f
        val dGoal = hypot(px - gx, py - gy)

        val opps = st.players.filter { it.team == 1 }
        val nearest = opps.minByOrNull { hypot(it.det.cx - px, it.det.cy - py) }
        val oppD = nearest?.let { hypot(it.det.cx - px, it.det.cy - py) } ?: Float.MAX_VALUE
        val now = SystemClock.uptimeMillis()

        if (dGoal < h * 0.36f && now - lastShot > 500L) {
            mode = "shoot"
            shoot(px, py, gx, gy)
            lastShot = now
            return
        }

        if (nearest != null && oppD < h * 0.13f && now - lastPass > 320L) {
            val mate = st.players
                .filter { it.team == 0 && it !== own }
                .filter { laneClear(px, py, it.det.cx, it.det.cy, opps) }
                .minByOrNull { hypot(it.det.cx - gx, it.det.cy - gy) }
            if (mate != null) {
                mode = "pass"
                input.tap(c.passX * w, c.passY * h)
                lastPass = now
                return
            }
        }

        mode = "dribble"
        var tx = gx
        var ty = gy
        if (nearest != null && oppD < h * 0.17f) {
            val ox = nearest.det.cx - px
            val oy = nearest.det.cy - py
            val len = hypot(ox, oy) + 1e-3f
            val k = h * 0.16f
            tx = px - oy / len * k
            ty = py + ox / len * k
        }
        steer(px, py, tx, ty)

        if ((nearest == null || oppD > h * 0.26f) && now - lastSprint > 240L) {
            input.hold(c.sprintX * w, c.sprintY * h, 200L)
            lastSprint = now
        }
    }

    private fun steer(px: Float, py: Float, tx: Float, ty: Float) {
        val dx = tx - px
        val dy = ty - py
        val len = hypot(dx, dy) + 1e-3f
        val ux = dx / len
        val uy = dy / len
        val cx = c.joyCx * w
        val cy = c.joyCy * h
        val r = c.joyR * h
        joy.move(cx, cy, cx + ux * r, cy + uy * r)
    }

    private fun shoot(px: Float, py: Float, gx: Float, gy: Float) {
        val sx = c.shootX * w
        val sy = c.shootY * h
        val dx = gx - px
        val dy = gy - py
        val len = hypot(dx, dy) + 1e-3f
        val k = h * 0.10f
        input.swipe(sx, sy, sx + dx / len * k, sy + dy / len * k, 90L)
    }

    private fun laneClear(ax: Float, ay: Float, bx: Float, by: Float, opps: List<PlayerView>): Boolean {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy + 1e-3f
        for (o in opps) {
            val t = ((o.det.cx - ax) * dx + (o.det.cy - ay) * dy) / len2
            if (t < 0f || t > 1f) continue
            val cx = ax + t * dx
            val cy = ay + t * dy
            if (hypot(o.det.cx - cx, o.det.cy - cy) < h * 0.05f) return false
        }
        return true
    }
}
