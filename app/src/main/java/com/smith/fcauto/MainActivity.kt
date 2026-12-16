package com.smith.fcauto

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.smith.fcauto.bot.BotEngine
import com.smith.fcauto.calib.CalibrationActivity

class MainActivity : Activity() {

    private val reqProjection = 100
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 140, 56, 56)
        }

        status = TextView(this).apply {
            text = "listo"
            textSize = 14f
        }
        col.addView(status)

        fun btn(label: String, onClick: () -> Unit) {
            col.addView(Button(this).apply {
                text = label
                setOnClickListener { onClick() }
            })
        }

        btn("1 · permiso overlay") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }

        btn("2 · permiso accesibilidad") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btn("3 · captura + arrancar") {
            val mgr = getSystemService(MediaProjectionManager::class.java)
            startActivityForResult(mgr.createScreenCaptureIntent(), reqProjection)
        }

        btn("4 · calibrar controles") {
            startActivity(Intent(this, CalibrationActivity::class.java))
        }

        setContentView(ScrollView(this).apply { addView(col) })
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != reqProjection || resultCode != RESULT_OK || data == null) return

        val mgr = getSystemService(MediaProjectionManager::class.java)
        CaptureService.projection = mgr.getMediaProjection(resultCode, data)

        startForegroundService(Intent(this, CaptureService::class.java))
        startService(Intent(this, OverlayService::class.java))

        val bot = BotEngine.instance ?: BotEngine(this).also { it.start() }
        CaptureService.sink = { frame -> bot.offer(frame) }
        status.text = "capturando · bot activo"
    }
}
