package com.smith.fcauto.perception

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

/**
 * Respaldo clásico cuando YOLO pierde el balón: busca una mancha casi blanca,
 * redonda y del tamaño esperado alrededor de la posición predicha por el
 * tracker. No reemplaza al detector; solo evita que el bot quede ciego entre
 * frames con motion blur.
 */
class BallSpotter {

    private var px = IntArray(0)
    private var mask = BooleanArray(0)
    private var queue = IntArray(0)

    fun find(frame: Bitmap, hint: BallFix): Det? {
        val h = frame.height.toFloat()
        val radius = max(hint.r, h * 0.007f).coerceIn(2.5f, h * 0.05f)
        val search = max(h * 0.055f, radius * 6f).coerceAtMost(h * 0.16f)
        val x0 = (hint.x - search).toInt().coerceIn(0, frame.width - 1)
        val y0 = (hint.y - search).toInt().coerceIn(0, frame.height - 1)
        val x1 = (hint.x + search).toInt().coerceIn(x0 + 1, frame.width)
        val y1 = (hint.y + search).toInt().coerceIn(y0 + 1, frame.height)
        val rw = x1 - x0
        val rh = y1 - y0
        if (rw < 8 || rh < 8) return null

        val step = if (frame.width >= 900) 3 else 2
        val gw = (rw + step - 1) / step
        val gh = (rh + step - 1) / step
        val n = gw * gh
        if (px.size < rw * rh) px = IntArray(rw * rh)
        if (mask.size < n) mask = BooleanArray(n)
        if (queue.size < n) queue = IntArray(n)

        runCatching { frame.getPixels(px, 0, rw, x0, y0, rw, rh) }.getOrElse { return null }

        for (gy in 0 until gh) {
            val sy = min(gy * step, rh - 1)
            for (gx in 0 until gw) {
                val sx = min(gx * step, rw - 1)
                val p = px[sy * rw + sx]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                val v = mx / 255f
                val s = if (mx == 0) 0f else (mx - mn).toFloat() / mx
                mask[gy * gw + gx] = v >= 0.58f && s <= 0.40f
            }
        }

        val expGrid = (radius * 2f / step).coerceAtLeast(1.6f)
        var best: Det? = null
        var bestScore = 0f

        for (start in 0 until n) {
            if (!mask[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            mask[start] = false

            var count = 0
            var minX = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var minY = Int.MAX_VALUE
            var maxY = Int.MIN_VALUE
            var sumX = 0f
            var sumY = 0f

            while (head < tail) {
                val idx = queue[head++]
                val gx = idx % gw
                val gy = idx / gw
                count++
                minX = min(minX, gx)
                maxX = max(maxX, gx)
                minY = min(minY, gy)
                maxY = max(maxY, gy)
                sumX += gx
                sumY += gy

                if (gx > 0 && mask[idx - 1]) { mask[idx - 1] = false; queue[tail++] = idx - 1 }
                if (gx + 1 < gw && mask[idx + 1]) { mask[idx + 1] = false; queue[tail++] = idx + 1 }
                if (gy > 0 && mask[idx - gw]) { mask[idx - gw] = false; queue[tail++] = idx - gw }
                if (gy + 1 < gh && mask[idx + gw]) { mask[idx + gw] = false; queue[tail++] = idx + gw }
            }

            if (count < 3) continue
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (bw < expGrid * 0.40f || bh < expGrid * 0.40f) continue
            if (bw > expGrid * 3.2f || bh > expGrid * 3.2f) continue

            val aspect = min(bw, bh).toFloat() / max(bw, bh)
            if (aspect < 0.45f) continue
            val fill = count.toFloat() / (bw * bh)
            if (fill < 0.20f) continue

            val cx = x0 + (sumX / count) * step
            val cy = y0 + (sumY / count) * step
            val dist = kotlin.math.hypot((cx - hint.x).toDouble(), (cy - hint.y).toDouble()).toFloat()
            if (dist > search * 1.15f) continue

            val score = 0.45f * fill.coerceAtMost(1f) +
                0.35f * aspect +
                0.20f * (1f - dist / (search * 1.15f)).coerceIn(0f, 1f)
            if (score > bestScore) {
                bestScore = score
                val bx = x0 + minX * step
                val by = y0 + minY * step
                val br = x0 + min(frame.width - 1, (maxX + 1) * step)
                val bb = y0 + min(frame.height - 1, (maxY + 1) * step)
                best = Det(ObjClass.BALL, (score * 0.45f).coerceIn(0.08f, 0.45f), bx.toFloat(), by.toFloat(), br.toFloat(), bb.toFloat())
            }
        }

        return if (bestScore >= 0.48f) best else null
    }
}
