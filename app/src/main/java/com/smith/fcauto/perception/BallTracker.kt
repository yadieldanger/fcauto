package com.smith.fcauto.perception

import kotlin.math.hypot

data class BallFix(val x: Float, val y: Float, val conf: Float, val fresh: Boolean)

class BallTracker(private val gate: Float = 140f, private val maxMiss: Int = 8) {

    private var x = 0f
    private var y = 0f
    private var vx = 0f
    private var vy = 0f
    private var seen = false
    private var miss = 0

    fun update(dets: List<Det>): BallFix? {
        val balls = dets.filter { it.cls == ObjClass.BALL }
        val predX = x + vx
        val predY = y + vy

        val best = if (seen) {
            balls.minByOrNull { hypot((it.cx - predX).toDouble(), (it.cy - predY).toDouble()) }
                ?.takeIf { hypot((it.cx - predX).toDouble(), (it.cy - predY).toDouble()) < gate }
        } else {
            balls.maxByOrNull { it.score }
        }

        if (best != null) {
            val nx = best.cx
            val ny = best.cy
            if (seen) {
                vx = nx - x
                vy = ny - y
            }
            x = nx
            y = ny
            seen = true
            miss = 0
            return BallFix(x, y, best.score, fresh = true)
        }

        if (seen && miss < maxMiss) {
            miss++
            x = predX
            y = predY
            return BallFix(x, y, 0f, fresh = false)
        }

        seen = false
        return null
    }
}
