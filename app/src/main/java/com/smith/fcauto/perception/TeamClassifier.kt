package com.smith.fcauto.perception

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class TeamGuess(val team: Int, val conf: Float)

/**
 * Clasificador de equipo por histograma de color del torso.
 *
 * Un promedio de hue falla con camisetas rayadas, blancas o negras y con
 * cambios de iluminación. Acá se guardan 3 muestras por equipo y se promedian
 * histogramas HSV (hue 12 bins + gris, saturación 3, brillo 3). La comparación
 * es intersección de histogramas: 0 = nada en común, 1 = idéntico.
 */
class TeamClassifier(ctx: Context) {

    companion object {
        private const val BINS = 117
        private const val MIN_SIM = 0.42f
        private const val MARGIN = 0.055f
        private const val KEY_OWN = "ownProfileV2"
        private const val KEY_OPP = "oppProfileV2"
    }

    private val prefs = ctx.getSharedPreferences("fcauto", Context.MODE_PRIVATE)

    @Volatile private var ownProfile: FloatArray? = load(KEY_OWN)
    @Volatile private var oppProfile: FloatArray? = load(KEY_OPP)
    @Volatile private var ownHue = prefs.getFloat("ownHue", -1f)
    @Volatile private var oppHue = prefs.getFloat("oppHue", -1f)
    private var lastReload = 0L

    private var pixels = IntArray(0)
    private val hsv = FloatArray(3)

    /** Otra instancia (pantalla de calibración) puede guardar o borrar perfiles. */
    private fun reloadIfNeeded() {
        val now = SystemClock.uptimeMillis()
        if (now - lastReload < 500L) return
        lastReload = now
        ownProfile = load(KEY_OWN)
        oppProfile = load(KEY_OPP)
        ownHue = prefs.getFloat("ownHue", -1f)
        oppHue = prefs.getFloat("oppHue", -1f)
    }

    fun hasProfiles(): Boolean {
        reloadIfNeeded()
        return ownProfile != null && oppProfile != null
    }

    /** Tres muestras por equipo: promedia el histograma y guarda. */
    fun calibrateSamples(frame: Bitmap, own: List<Det>, opp: List<Det>): Boolean {
        val ownHist = average(frame, own)
        val oppHist = average(frame, opp)
        if (ownHist == null || oppHist == null) return false

        ownProfile = ownHist
        oppProfile = oppHist
        prefs.edit()
            .putString(KEY_OWN, encode(ownHist))
            .putString(KEY_OPP, encode(oppHist))
            .apply()
        return true
    }

    fun calibrate(frame: Bitmap, own: Det, opp: Det): Boolean =
        calibrateSamples(frame, listOf(own), listOf(opp))

    fun clear() {
        ownProfile = null
        oppProfile = null
        ownHue = -1f
        oppHue = -1f
        prefs.edit()
            .remove(KEY_OWN).remove(KEY_OPP)
            .remove("ownHue").remove("oppHue")
            .apply()
    }

    fun classify(frame: Bitmap, d: Det): TeamGuess {
        reloadIfNeeded()
        val hist = torsoHistogram(frame, d)
        val own = ownProfile
        val opp = oppProfile

        if (hist == null || own == null || opp == null) return legacy(frame, d)

        val so = similarity(own, hist)
        val sr = similarity(opp, hist)
        val best = max(so, sr)
        val diff = abs(so - sr)
        val team = when {
            best < MIN_SIM -> -1
            diff < MARGIN -> -1
            so > sr -> 0
            else -> 1
        }
        return TeamGuess(team, best)
    }

    fun teamOf(frame: Bitmap, d: Det): Int = classify(frame, d).team

    private fun average(frame: Bitmap, dets: List<Det>): FloatArray? {
        if (dets.isEmpty()) return null
        val acc = FloatArray(BINS)
        var used = 0
        for (d in dets) {
            val h = torsoHistogram(frame, d) ?: continue
            for (i in 0 until BINS) acc[i] += h[i]
            used++
        }
        if (used == 0) return null
        val sum = acc.sum()
        if (sum < 1e-6f) return null
        for (i in 0 until BINS) acc[i] /= sum
        return acc
    }

    private fun torsoHistogram(bmp: Bitmap, d: Det): FloatArray? {
        val x0 = (d.x1 + d.w * 0.30f).toInt().coerceIn(0, bmp.width - 1)
        val x1 = (d.x2 - d.w * 0.30f).toInt().coerceAtLeast(x0 + 1).coerceAtMost(bmp.width)
        val y0 = (d.y1 + d.h * 0.20f).toInt().coerceIn(0, bmp.height - 1)
        val y1 = (d.y2 - d.h * 0.45f).toInt().coerceAtLeast(y0 + 1).coerceAtMost(bmp.height)
        val rw = x1 - x0
        val rh = y1 - y0
        if (rw < 2 || rh < 2) return null

        val need = rw * rh
        if (pixels.size < need) pixels = IntArray(need)
        runCatching { bmp.getPixels(pixels, 0, rw, x0, y0, rw, rh) }.getOrElse { return null }

        val hist = FloatArray(BINS)
        var n = 0
        var y = 0
        while (y < rh) {
            val row = y * rw
            var x = 0
            while (x < rw) {
                val p = pixels[row + x]
                Color.RGBToHSV((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF, hsv)
                val h = hsv[0]
                val s = hsv[1]
                val v = hsv[2]
                if (v < 0.06f) {
                    x += 2
                    continue
                }
                // Pasto: verde saturado. Se ignora para no promediar cancha con camiseta.
                if (h in 60f..170f && s > 0.28f) {
                    x += 2
                    continue
                }

                val hb = if (s < 0.18f) 12 else (h / 30f).toInt().coerceIn(0, 11)
                val sb = when {
                    s < 0.18f -> 0
                    s < 0.50f -> 1
                    else -> 2
                }
                val vb = when {
                    v < 0.32f -> 0
                    v < 0.68f -> 1
                    else -> 2
                }
                hist[hb * 9 + sb * 3 + vb] += 1f
                n++
                x += 2
            }
            y += 2
        }
        if (n < 24) return null
        for (i in hist.indices) hist[i] /= n.toFloat()
        return hist
    }

    private fun similarity(a: FloatArray, b: FloatArray): Float {
        var inter = 0f
        for (i in 0 until BINS) inter += min(a[i], b[i])
        return inter
    }

    /** Compatibilidad con calibraciones viejas de un solo hue. */
    private fun legacy(frame: Bitmap, d: Det): TeamGuess {
        if (ownHue < 0f || oppHue < 0f) return TeamGuess(-1, 0f)
        val h = torsoHue(frame, d) ?: return TeamGuess(-1, 0f)
        val toOwn = hueDist(h, ownHue)
        val toOpp = hueDist(h, oppHue)
        val conf = (1f - min(toOwn, toOpp) / 180f).coerceIn(0f, 1f)
        return when {
            toOwn < 24f && toOwn < toOpp -> TeamGuess(0, conf)
            toOpp < 24f && toOpp < toOwn -> TeamGuess(1, conf)
            else -> TeamGuess(-1, conf)
        }
    }

    private fun torsoHue(bmp: Bitmap, d: Det): Float? {
        val x0 = (d.x1 + d.w * 0.30f).toInt().coerceIn(0, bmp.width - 1)
        val x1 = (d.x2 - d.w * 0.30f).toInt().coerceAtLeast(x0 + 1).coerceAtMost(bmp.width)
        val y0 = (d.y1 + d.h * 0.20f).toInt().coerceIn(0, bmp.height - 1)
        val y1 = (d.y2 - d.h * 0.45f).toInt().coerceAtLeast(y0 + 1).coerceAtMost(bmp.height)
        var sc = 0.0
        var ss = 0.0
        var n = 0
        val localHsv = FloatArray(3)
        for (y in y0 until y1 step 2) {
            for (x in x0 until x1 step 2) {
                val p = bmp.getPixel(x, y)
                Color.RGBToHSV((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF, localHsv)
                if (localHsv[1] < 0.25f || localHsv[2] < 0.15f) continue
                if (localHsv[0] in 70f..160f && localHsv[1] > 0.30f) continue
                val r = Math.toRadians(localHsv[0].toDouble())
                sc += Math.cos(r)
                ss += Math.sin(r)
                n++
            }
        }
        if (n < 30) return null
        val deg = Math.toDegrees(kotlin.math.atan2(ss, sc)).toFloat()
        return (deg + 360f) % 360f
    }

    private fun hueDist(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    private fun encode(h: FloatArray): String = h.joinToString(",") { "%.4f".format(java.util.Locale.US, it) }

    private fun load(key: String): FloatArray? {
        val raw = prefs.getString(key, null) ?: return null
        val parts = raw.split(",")
        if (parts.size != BINS) return null
        return runCatching { FloatArray(BINS) { parts[it].toFloat() } }.getOrNull()
    }
}
