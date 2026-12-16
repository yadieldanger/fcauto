package com.smith.fcauto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.smith.fcauto.bot.BotEngine
import com.smith.fcauto.bot.DebugView
import com.smith.fcauto.perception.MatchState

/**
 * Panel flotante. También es foreground service (tipo specialUse): un servicio
 * normal en segundo plano lo mata Android a los pocos minutos, y HyperOS antes.
 */
class OverlayService : Service() {

    companion object {
        @Volatile var instance: OverlayService? = null
        const val CH = "fcauto_panel"
        const val NOTIF_ID = 2
    }

    private lateinit var wm: WindowManager
    private var panel: LinearLayout? = null
    private var status: TextView? = null
    private var warnView: TextView? = null
    private lateinit var lp: WindowManager.LayoutParams
    private var debug: DebugView? = null
    private var dx = 0f
    private var dy = 0f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH, "Panel de fcauto", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Control flotante del bot"
                setShowBadge(false)
            }
        )
        startForegroundCompat()

        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF010151C.toInt())
            setPadding(dp(18), dp(12), dp(18), dp(14))
        }
        panel = p

        val st = TextView(this).apply {
            text = "manual"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        status = st
        p.addView(st)

        val wv = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#FFB4A8"))
            maxWidth = dp(190)
            visibility = View.GONE
        }
        warnView = wv
        p.addView(wv)

        fun btn(label: String, accent: Boolean = false, onClick: () -> Unit) {
            p.addView(Button(this).apply {
                text = label
                textSize = 11f
                isAllCaps = false
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(if (accent) 0xFF1565C0.toInt() else 0xFF263849.toInt())
                minHeight = 0
                minimumHeight = 0
                setPadding(dp(10), dp(2), dp(10), dp(2))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
                setOnClickListener { onClick() }
            })
        }

        btn("AUTO ON", accent = true) {
            when {
                AutoTouchService.instance == null -> setWarning("Accesibilidad apagada: abrí AJUSTES y activala")
                !CaptureService.active -> setWarning("Captura detenida: abrí AJUSTES")
                else -> {
                    Fsm.autoEnabled = true
                    setWarning(CaptureService.warning)
                }
            }
        }
        btn("AUTO OFF") { Fsm.autoEnabled = false }
        btn("DEBUG") { toggleDebug() }
        btn("CALIBRAR") {
            Fsm.autoEnabled = false
            BotEngine.instance?.dropInput()
            com.smith.fcauto.calib.CalibrationActivity.frozenFrame =
                CaptureService.latest?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
            com.smith.fcauto.calib.CalibrationActivity.frozenDets =
                BotEngine.lastState?.players?.map { it.det }
            startActivity(
                Intent(this, com.smith.fcauto.calib.CalibrationActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        btn("PLANTILLAS") {
            Fsm.autoEnabled = false
            BotEngine.instance?.dropInput()
            val frame = CaptureService.latest?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
            if (frame == null) {
                setWarning("Sin frame: activá la captura antes de crear plantillas")
            } else {
                com.smith.fcauto.templates.TemplateEditorActivity.frozenFrame = frame
                startActivity(
                    Intent(this, com.smith.fcauto.templates.TemplateEditorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
        btn("DATOS ON/OFF") {
            val on = com.smith.fcauto.dataset.DatasetRecorder.toggle(this)
            setWarning(
                if (on) "Grabando dataset (~2 fps) en ${com.smith.fcauto.dataset.DatasetRecorder.dir(this).absolutePath}"
                else "Dataset detenido: ${com.smith.fcauto.dataset.DatasetRecorder.count} frames guardados"
            )
        }
        btn("AJUSTES") {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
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
            x = dp(12)
            y = dp(120)
        }

        // Arrastrar el panel desde la línea de estado.
        st.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dx = ev.rawX - lp.x
                    dy = ev.rawY - lp.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (ev.rawX - dx).toInt()
                    lp.y = (ev.rawY - dy).toInt()
                    runCatching { wm.updateViewLayout(p, lp) }
                    true
                }
                else -> true
            }
        }

        val added = runCatching { wm.addView(p, lp) }.isSuccess
        if (!added) {
            instance = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        setWarning(CaptureService.warning ?: CaptureService.lastError)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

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
        if (runCatching { wm.addView(v, params) }.isSuccess) debug = v
    }

    fun setWarning(w: String?) {
        val tv = warnView ?: return
        tv.post {
            val text = w ?: ""
            if (tv.text.toString() == text) return@post
            tv.text = text
            tv.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
    }

    fun render(st: MatchState, s: String) {
        val tv = status ?: return
        tv.post {
            tv.text = "$s · ${"%.0f".format(Fsm.fps)} fps"
            debug?.set(st)
        }
    }

    override fun onDestroy() {
        instance = null
        debug?.let { runCatching { wm.removeView(it) } }
        debug = null
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = Notification.Builder(this, CH)
            .setContentTitle("fcauto")
            .setContentText("Panel flotante activo")
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
