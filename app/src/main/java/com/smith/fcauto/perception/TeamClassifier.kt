package com.smith.fcauto.perception

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class TeamClassifier(ctx: Context) {

    private val prefs = ctx.getSharedPreferences("fcauto", Context.MODE_PRIVATE)

    @Volatile private var ownHue = -1f
    @Volatile private var oppHue = -1f
    private var lastReload = 0L

    private fun reload() {
        val now = SystemClock.uptimeMillis()
        if (now - lastReload < 1000) return
        lastReload = now
        ownHue = prefs.getFloat("ownHue", -1f)
        oppHue = prefs.getFloat("oppHue", -1f)
    }

    fun calibrate(frame: Bitmap, own: Det, opp: Det) {
        val o = torsoHue(frame, own)
        val r = torsoHue(frame, opp)
        prefs.edit().apply {
            if (o != null) putFloat("ownHue", o)
            if (r != null) putFloat("oppHue", r)
        }.apply()
        ownHue = o ?: ownHue
        oppHue = r ?: oppHue
    }

    /** 0 = propio · 1 = rival · -1 = sin calibración o color dudoso */
    fun teamOf(frame: Bitmap, d: Det): Int {
        reload()
        val h = torsoHue(frame, d) ?: return -1
        val toOwn = if (ownHue >= 0f) hueDist(h, ownHue) else 999f
        val toOpp = if (oppHue >= 0f) hueDist(h, oppHue) else 999f
        return when {
            toOwn < 24f && toOwn < toOpp -> 0
            toOpp < 24f && toOpp < toOwn -> 1
            else -> -1
        }
    }

    private fun hueDist(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    private fun torsoHue(bmp: Bitmap, d: Det): Float? {
        val x0 = (d.x1 + d.w * 0.30f).toInt().coerceIn(0, bmp.width - 1)
        val x1 = (d.x2 - d.w * 0.30f).toInt().coerceAtLeast(x0 + 1).coerceAtMost(bmp.width)
        val y0 = (d.y1 + d.h * 0.22f).toInt().coerceIn(0, bmp.height - 1)
        val y1 = (d.y2 - d.h * 0.45f).toInt().coerceAtLeast(y0 + 1).coerceAtMost(bmp.height)

        var sc = 0.0
        var ss = 0.0
        var n = 0
        val hsv = FloatArray(3)
        for (y in y0 until y1 step 2) {
            for (x in x0 until x1 step 2) {
                val p = bmp.getPixel(x, y)
                Color.RGBToHSV((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF, hsv)
                val h = hsv[0]
                val s = hsv[1]
                val v = hsv[2]
                if (s < 0.25f || v < 0.15f) continue
                if (h in 70f..160f && s > 0.30f) continue   // pasto
                val r = Math.toRadians(h.toDouble())
                sc += cos(r)
                ss += sin(r)
                n++
            }
        }
        if (n < 30) return null
        val deg = Math.toDegrees(atan2(ss, sc)).toFloat()
        return (deg + 360f) % 360f
    }
}
