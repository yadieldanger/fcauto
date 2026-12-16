package com.smith.fcauto.perception

import android.content.Context
import kotlin.math.abs

data class Pt(val x: Float, val y: Float)
data class FieldPt(val x: Float, val y: Float)   // metros · cancha 105 x 68

class PitchMapper(ctx: Context) {

    private val prefs = ctx.getSharedPreferences("fcauto", Context.MODE_PRIVATE)
    private var h: FloatArray? = null

    val ready: Boolean get() = h != null

    init {
        val s = prefs.getString("pitchH", null)
        if (s != null) {
            h = s.split(",").map { it.toFloat() }.toFloatArray()
        }
    }

    fun calibrate(screen: List<Pt>, world: List<FieldPt>) {
        require(screen.size == 4 && world.size == 4)
        h = solve(screen, world)
        prefs.edit().putString("pitchH", h!!.joinToString(",")).apply()
    }

    fun map(px: Float, py: Float): FieldPt? {
        val m = h ?: return null
        val w = m[6] * px + m[7] * py + m[8]
        if (abs(w) < 1e-6f) return null
        return FieldPt(
            (m[0] * px + m[1] * py + m[2]) / w,
            (m[3] * px + m[4] * py + m[5]) / w
        )
    }

    private fun solve(src: List<Pt>, dst: List<FieldPt>): FloatArray {
        val a = Array(8) { DoubleArray(8) }
        val b = DoubleArray(8)
        for (i in 0 until 4) {
            val x = src[i].x.toDouble()
            val y = src[i].y.toDouble()
            val u = dst[i].x.toDouble()
            val v = dst[i].y.toDouble()
            a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -x * u, -y * u)
            b[2 * i] = u
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -x * v, -y * v)
            b[2 * i + 1] = v
        }
        val x = gauss(a, b)
        return floatArrayOf(
            x[0].toFloat(), x[1].toFloat(), x[2].toFloat(),
            x[3].toFloat(), x[4].toFloat(), x[5].toFloat(),
            x[6].toFloat(), x[7].toFloat(), 1f
        )
    }

    private fun gauss(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val n = 8
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
            val tmp = a[col]; a[col] = a[piv]; a[piv] = tmp
            val tb = b[col]; b[col] = b[piv]; b[piv] = tb
            val d = a[col][col]
            if (abs(d) < 1e-12) continue
            for (r in col + 1 until n) {
                val f = a[r][col] / d
                for (c in col until n) a[r][c] -= f * a[col][c]
                b[r] -= f * b[col]
            }
        }
        val x = DoubleArray(n)
        for (i in n - 1 downTo 0) {
            var s = b[i]
            for (c in i + 1 until n) s -= a[i][c] * x[c]
            x[i] = s / a[i][i]
        }
        return x
    }
}
