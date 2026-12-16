package com.smith.fcauto.perception

import android.graphics.Bitmap
import kotlin.math.sqrt

class GrayFrame(val w: Int, val h: Int, val data: FloatArray)

class Template(val w: Int, val h: Int, val data: FloatArray) {
    val norm: Float

    init {
        var s = 0f
        for (y in 0 until h step 2) {
            for (x in 0 until w step 2) {
                val v = data[y * w + x]
                s += v * v
            }
        }
        norm = sqrt(s) + 1e-6f
    }
}

/**
 * NCC de plantillas sobre gris a 1/8 de resolución.
 * Pensado para menús a ~3 Hz, no para el partido.
 */
class TemplateMatcher(private val scale: Float = 0.125f) {

    fun frame(bmp: Bitmap): GrayFrame {
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        val out = FloatArray(w * h)
        val stepX = bmp.width.toFloat() / w
        val stepY = bmp.height.toFloat() / h
        for (y in 0 until h) {
            val sy = (y * stepY).toInt().coerceIn(0, bmp.height - 1)
            for (x in 0 until w) {
                val sx = (x * stepX).toInt().coerceIn(0, bmp.width - 1)
                val p = bmp.getPixel(sx, sy)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                out[y * w + x] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            }
        }
        return GrayFrame(w, h, out)
    }

    fun template(bmp: Bitmap): Template {
        val f = frame(bmp)
        return Template(f.w, f.h, f.data)
    }

    fun score(f: GrayFrame, t: Template): Float {
        if (t.w >= f.w || t.h >= f.h) return 0f
        var best = 0f
        val maxY = f.h - t.h
        val maxX = f.w - t.w
        for (oy in 0..maxY) {
            for (ox in 0..maxX) {
                var sum = 0f
                var sumSq = 0f
                var ty = 0
                while (ty < t.h) {
                    val fRow = (oy + ty) * f.w + ox
                    val tRow = ty * t.w
                    var tx = 0
                    while (tx < t.w) {
                        val v = f.data[fRow + tx]
                        sum += v * t.data[tRow + tx]
                        sumSq += v * v
                        tx += 2
                    }
                    ty += 2
                }
                val denom = sqrt(sumSq) * t.norm
                if (denom < 1e-6f) continue
                val s = sum / denom
                if (s > best) best = s
            }
        }
        return best
    }
}
