package com.smith.fcauto.bot

import android.content.Context
import android.os.SystemClock
import com.smith.fcauto.input.InputBackend
import com.smith.fcauto.perception.MatchState
import com.smith.fcauto.perception.PlayerView
import kotlin.math.hypot

/**
 * Política geométrica con estado de posesión explícito.
 *
 * El arco rival está arriba (0.5w, 0.055h) y el propio abajo. Cada tick decide:
 *  - attack: el jugador propio más cercano controla el balón.
 *  - defense: lo controla el rival más cercano.
 *  - loose: nadie lo tiene; se persigue.
 * En defensa se cierra el carril hacia el arco propio, no se persigue la
 * posición actual del balón, y se usa quite/cambio solo si fueron calibrados.
 */
class Policy(ctx: Context, private val input: InputBackend, private val joy: JoyDriver) {

    private val app = ctx.applicationContext

    @Volatile private var c = Controls.load(app)
    private var lastReload = 0L
    private var w = 1080f
    private var h = 2400f
    private var lastShot = 0L
    private var lastPass = 0L
    private var lastSprint = 0L
    private var lastTackle = 0L
    private var lastSwitch = 0L

    @Volatile var mode = "idle"
        private set

    @Synchronized
    fun reset() {
        joy.release()
        mode = "idle"
    }

    @Synchronized
    fun tick(st: MatchState) {
        val now = SystemClock.uptimeMillis()
        if (now - lastReload > 1000L) {
            lastReload = now
            c = Controls.load(app)
        }
        w = st.w.toFloat()
        h = st.h.toFloat()

        val ball = st.ball
        if (ball == null) {
            joy.release()
            mode = "no-ball"
            return
        }

        val ownSorted = st.players.filter { it.team == 0 }
            .sortedBy { hypot(it.det.cx - ball.x, it.det.cy - ball.y) }
        val own = ownSorted.firstOrNull()
        if (own == null) {
            joy.release()
            mode = "no-team"
            return
        }
        val opps = st.players.filter { it.team == 1 }
        val opp = opps.minByOrNull { hypot(it.det.cx - ball.x, it.det.cy - ball.y) }

        val ownD = hypot(own.det.cx - ball.x, own.det.cy - ball.y)
        val oppD = opp?.let { hypot(it.det.cx - ball.x, it.det.cy - ball.y) } ?: Float.MAX_VALUE

        val ownHasBall = ownD <= h * 0.12f && ownD + h * 0.025f < oppD
        val oppHasBall = !ownHasBall && oppD <= h * 0.12f && oppD + h * 0.020f < ownD

        when {
            ownHasBall -> attack(st, own, opps, opp, ownD, now)
            oppHasBall -> defense(st, own, opp, ownD, ownSorted.size, now)
            else -> loose(own, ownD, now, ball.x, ball.y)
        }
    }

    private fun attack(
        st: MatchState, own: PlayerView, opps: List<PlayerView>, opp: PlayerView?,
        ownD: Float, now: Long
    ) {
        val px = own.det.cx
        val py = own.det.cy
        val gx = w * 0.5f
        val gy = h * 0.055f
        val dGoal = hypot(px - gx, py - gy)
        val nearest = opps.minByOrNull { hypot(it.det.cx - px, it.det.cy - py) }
        val oppD = nearest?.let { hypot(it.det.cx - px, it.det.cy - py) } ?: Float.MAX_VALUE

        // Tiro solo si el arco está a distancia razonable y el carril no está
        // bloqueado; a quemarropa se perdona el bloqueo por el movimiento.
        val shotLane = laneClear(px, py, gx, gy, opps) || dGoal < h * 0.17f
        if (dGoal < h * 0.36f && shotLane && now - lastShot > 500L) {
            mode = "attack/shot"
            steer(px, py, gx, gy)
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
                mode = "attack/pass"
                steer(px, py, mate.det.cx, mate.det.cy)
                input.tap(c.passX * w, c.passY * h)
                lastPass = now
                return
            }
        }

        mode = "attack/dribble"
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

    private fun defense(
        st: MatchState, own: PlayerView, opp: PlayerView?, ownD: Float,
        ownCount: Int, now: Long
    ) {
        val ox = own.det.cx
        val oy = own.det.cy
        val bx = st.ball?.x ?: return
        val by = st.ball?.y ?: return
        val ownGoalX = w * 0.5f
        val ownGoalY = h * 0.95f

        // Cambio de jugador: solo en campo propio, con el rival lejos de nuestro
        // defensor y si el usuario calibró el botón. Se limita para no ciclar.
        if (c.extrasCalibrated && opp != null && ownCount > 1 &&
            by > h * 0.38f && ownD > h * 0.15f && now - lastSwitch > 2800L
        ) {
            mode = "defense/switch"
            input.tap(c.switchX * w, c.switchY * h)
            lastSwitch = now
        } else {
            mode = "defense/intercept"
        }

        // Quite cuando el rival que lleva la pelota ya está encima del defensor.
        if (mode != "defense/switch" && c.extrasCalibrated && opp != null) {
            val carrierD = hypot(opp.det.cx - ox, opp.det.cy - oy)
            if (carrierD <= h * 0.075f && now - lastTackle > 800L) {
                mode = "defense/tackle"
                input.tap(c.tackleX * w, c.tackleY * h)
                lastTackle = now
            }
        }

        // Cerrar el carril: pararse entre balón y arco propio, un 25% hacia el arco.
        val gx = bx + (ownGoalX - bx) * 0.25f
        val gy = by + (ownGoalY - by) * 0.25f
        val targetX = if (ownD < h * 0.10f) bx else gx
        val targetY = if (ownD < h * 0.10f) by else gy
        steer(ox, oy, targetX, targetY)

        if (ownD > h * 0.20f && now - lastSprint > 280L) {
            input.hold(c.sprintX * w, c.sprintY * h, 200L)
            lastSprint = now
        }
    }

    private fun loose(own: PlayerView, ownD: Float, now: Long, bx: Float, by: Float) {
        mode = if (ownD > h * 0.20f) "loose/chase" else "loose/collect"
        steer(own.det.cx, own.det.cy, bx, by)
        if (ownD > h * 0.18f && now - lastSprint > 280L) {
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
