package com.smith.fcauto

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.smith.fcauto.bot.DebugView
import com.smith.fcauto.perception.MatchState

class OverlayService : Service() {

    companion object {
        @Volatile var instance: OverlayService? = null
    }

    private lateinit var wm: WindowManager
    private lateinit var panel: LinearLayout
    private lateinit var lp: WindowManager.LayoutParams
    private lateinit var status: TextView
    private var debug: DebugView? = null
    private var dx = 0f
    private var dy = 0f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xDD101010.toInt())
            setPadding(28, 20, 28, 20)
        }

        status = TextView(this).apply {
            text = "manual"
            setTextColor(Color.WHITE)
            textSize = 12f
        }
        panel.addView(status)

        fun btn(label: String, onClick: () -> Unit) {
            panel.addView(Button(this).apply {
                text = label
                setOnClickListener { onClick() }
            })
        }

        btn("AUTO ON") { Fsm.autoEnabled = true }
        btn("AUTO OFF") { Fsm.autoEnabled = false }
        btn("DEBUG") { toggleDebug() }
        btn("CALIBRAR") {
            startActivity(
                Intent(this, com.smith.fcauto.calib.CalibrationActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }

        lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 30
            y = 240
        }
        wm.addView(panel, lp)

        panel.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = ev.rawX - lp.x
                    dy = ev.rawY - lp.y
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (ev.rawX - dx).toInt()
                    lp.y = (ev.rawY - dy).toInt()
                    wm.updateViewLayout(panel, lp)
                    true
                }
                else -> false
            }
        }
    }

    private fun toggleDebug() {
        val cur = debug
        if (cur != null) {
            runCatching { wm.removeView(cur) }
            debug = null
            return
        }
        val v = DebugView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(v, params)
        debug = v
    }

    fun render(st: MatchState, s: String) {
        status.post {
            status.text = "$s · ${"%.0f".format(Fsm.fps)} fps"
            debug?.set(st)
        }
    }

    override fun onDestroy() {
        instance = null
        debug?.let { runCatching { wm.removeView(it) } }
        runCatching { wm.removeView(panel) }
        super.onDestroy()
    }
}
