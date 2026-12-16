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
        "toca el boton de TIRO",
        "toca el boton de PASE",
        "toca el boton de SPRINT",
        "toca TU jugador (camiseta propia)",
        "toca un jugador RIVAL"
    )

    private var step = 0
    private var frame: Bitmap? = null
    private lateinit var label: TextView

    private var joyCx = 0.17f
    private var joyCy = 0.78f
    private var shootX = 0.88f
    private var shootY = 0.70f
    private var passX = 0.76f
    private var passY = 0.80f
    private var sprintX = 0.90f
    private var sprintY = 0.87f

    private var ownDet: Det? = null
    private var dets: List<Det> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val bmp = frozenFrame ?: CaptureService.latest
        val cachedDets = frozenDets
        frozenFrame = null
        frozenDets = null
        if (bmp == null) {
            Toast.makeText(this, "sin frame: activa la captura primero", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        frame = bmp
        dets = cachedDets ?: runCatching { Detector(this).detect(bmp) }.getOrDefault(emptyList())

        val root = FrameLayout(this)
        val img = ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = ScaleType.FIT_XY
        }
        label = TextView(this).apply {
            text = steps[0]
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xAA000000.toInt())
            setPadding(24, 24, 24, 24)
        }
        root.addView(img, FrameLayout.LayoutParams(-1, -1))
        root.addView(label, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)

        root.setOnTouchListener { _, ev ->
            if (ev.action != MotionEvent.ACTION_UP) return@setOnTouchListener true
            handleTap(ev.x / root.width, ev.y / root.height)
            true
        }
    }

    private fun handleTap(nx: Float, ny: Float) {
        when (step) {
            0 -> { joyCx = nx; joyCy = ny }
            1 -> { shootX = nx; shootY = ny }
            2 -> { passX = nx; passY = ny }
            3 -> {
                sprintX = nx
                sprintY = ny
                Controls.save(
                    this,
                    Controls(joyCx, joyCy, 0.10f, shootX, shootY, passX, passY, sprintX, sprintY)
                )
                Toast.makeText(this, "controles guardados", Toast.LENGTH_SHORT).show()
            }
            4 -> ownDet = nearestPlayer(nx, ny)
            5 -> {
                val opp = nearestPlayer(nx, ny)
                val f = frame
                val own = ownDet
                if (f != null && own != null && opp != null) {
                    TeamClassifier(this).calibrate(f, own, opp)
                    Toast.makeText(this, "equipos calibrados", Toast.LENGTH_SHORT).show()
                }
                finish()
                return
            }
        }
        step++
        label.text = steps.getOrNull(step) ?: "listo"
    }

    private fun nearestPlayer(nx: Float, ny: Float): Det? {
        val f = frame ?: return null
        val px = nx * f.width
        val py = ny * f.height
        return dets.filter { it.cls == ObjClass.PLAYER }
            .minByOrNull { hypot(it.cx - px, it.cy - py) }
    }
}
