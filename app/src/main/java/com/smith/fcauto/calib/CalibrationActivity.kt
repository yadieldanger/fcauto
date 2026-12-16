package com.smith.fcauto.calib

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ImageView.ScaleType
import android.widget.TextView
import android.widget.Toast
import com.smith.fcauto.CaptureService
import com.smith.fcauto.bot.Controls
import com.smith.fcauto.perception.Det
import com.smith.fcauto.perception.Detector
import com.smith.fcauto.perception.ObjClass
import com.smith.fcauto.perception.TeamClassifier
import kotlin.math.hypot

class CalibrationActivity : Activity() {

    companion object {
        /** Frame congelado por el overlay antes de abrir esta pantalla. */
        @Volatile var frozenFrame: Bitmap? = null
        @Volatile var frozenDets: List<Det>? = null
    }

    private val steps = listOf(
        "toca el CENTRO del joystick",
        "toca el botón de TIRO",
        "toca el botón de PASE",
        "toca el botón de SPRINT",
        "toca el botón de CAMBIO de jugador",
        "toca el botón de QUITE / BARRIDA",
        "toca TU jugador · muestra 1 de 3",
        "toca TU jugador · muestra 2 de 3",
        "toca TU jugador · muestra 3 de 3",
        "toca un jugador RIVAL · muestra 1 de 3",
        "toca un jugador RIVAL · muestra 2 de 3",
        "toca un jugador RIVAL · muestra 3 de 3"
    )

    private var step = 0
    private var frame: Bitmap? = null
    private lateinit var label: TextView
    private lateinit var resetBtn: TextView

    private var c = Controls(0.17f, 0.78f, 0.10f, 0.88f, 0.70f, 0.76f, 0.80f, 0.90f, 0.87f)
    private var ownSamples = ArrayList<Det>()
    private var oppSamples = ArrayList<Det>()
    private var dets: List<Det> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val bmp = frozenFrame ?: CaptureService.latest
        val cachedDets = frozenDets
        frozenFrame = null
        frozenDets = null
        if (bmp == null) {
            Toast.makeText(this, "sin frame: activá la captura primero", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        frame = bmp
        c = Controls.load(this)
        dets = cachedDets ?: runCatching { Detector(this).detect(bmp) }.getOrDefault(emptyList())

        val root = FrameLayout(this)
        val img = ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = ScaleType.FIT_XY
        }
        label = TextView(this).apply {
            text = steps[0]
            textSize = 17f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xAA000000.toInt())
            setPadding(24, 24, 24, 24)
        }
        resetBtn = TextView(this).apply {
            text = "REINICIAR MUESTRAS DE EQUIPO"
            textSize = 13f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xCC1565C0.toInt())
            setPadding(20, 16, 20, 16)
            gravity = Gravity.CENTER
            visibility = TextView.GONE
            setOnClickListener {
                ownSamples.clear()
                oppSamples.clear()
                step = 6
                refreshLabel()
                Toast.makeText(this@CalibrationActivity, "muestras borradas", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(img, FrameLayout.LayoutParams(-1, -1))
        root.addView(label, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        root.addView(resetBtn, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)

        root.setOnTouchListener { _, ev ->
            if (ev.action != MotionEvent.ACTION_UP) return@setOnTouchListener true
            handleTap(ev.x / root.width, ev.y / root.height)
            true
        }
    }

    private fun refreshLabel() {
        label.text = steps.getOrNull(step) ?: "listo"
        resetBtn.visibility = if (step >= 6) TextView.VISIBLE else TextView.GONE
    }

    private fun handleTap(nx: Float, ny: Float) {
        when (step) {
            0 -> { c = c.copy(joyCx = nx, joyCy = ny) }
            1 -> { c = c.copy(shootX = nx, shootY = ny) }
            2 -> { c = c.copy(passX = nx, passY = ny) }
            3 -> { c = c.copy(sprintX = nx, sprintY = ny) }
            4 -> { c = c.copy(switchX = nx, switchY = ny) }
            5 -> {
                c = c.copy(tackleX = nx, tackleY = ny, extrasCalibrated = true)
                Controls.save(this, c)
                Toast.makeText(this, "controles guardados", Toast.LENGTH_SHORT).show()
            }
            6, 7, 8 -> {
                val d = nearestPlayer(nx, ny)
                if (d == null) {
                    Toast.makeText(this, "no detecté un jugador ahí: probá sobre el torso", Toast.LENGTH_SHORT).show()
                    return
                }
                ownSamples += d
            }
            9, 10, 11 -> {
                val d = nearestPlayer(nx, ny)
                if (d == null) {
                    Toast.makeText(this, "no detecté un jugador ahí: probá sobre el torso", Toast.LENGTH_SHORT).show()
                    return
                }
                oppSamples += d
                if (step == 11) {
                    val f = frame
                    if (f != null && ownSamples.size == 3 && oppSamples.size == 3) {
                        val ok = TeamClassifier(this).calibrateSamples(f, ownSamples, oppSamples)
                        Toast.makeText(
                            this,
                            if (ok) "equipos calibrados con 3 muestras por lado"
                            else "no pude leer los colores: elegí jugadores más grandes y repetí",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    finish()
                    return
                }
            }
        }
        step++
        refreshLabel()
    }

    private fun nearestPlayer(nx: Float, ny: Float): Det? {
        val f = frame ?: return null
        val px = nx * f.width
        val py = ny * f.height
        return dets.filter { it.cls == ObjClass.PLAYER }
            .minByOrNull { hypot(it.cx - px, it.cy - py) }
            ?.takeIf { hypot(it.cx - px, it.cy - py) < f.height * 0.12f }
    }
}
