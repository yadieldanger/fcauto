package com.smith.fcauto

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.smith.fcauto.bot.BotEngine
import com.smith.fcauto.calib.CalibrationActivity
import com.smith.fcauto.device.DeviceHealth
import com.smith.fcauto.device.HyperOs
import com.smith.fcauto.templates.TemplateEditorActivity

class MainActivity : Activity() {

    private val reqProjection = 100
    private val reqNotif = 101
    private val main = Handler(Looper.getMainLooper())

    private lateinit var diag: TextView
    private lateinit var statusLine: TextView
    private lateinit var deviceLine: TextView

    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            main.postDelayed(this, 800L)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val bg = Color.parseColor("#0B0F14")
        val muted = Color.parseColor("#93A4B5")
        val body = Color.parseColor("#D7E3EE")

        val root = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(32))
        }
        root.addView(col)

        col.addView(TextView(this).apply {
            this.text = "fcauto"
            textSize = 27f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "FC Mobile sin root · edición Redmi / HyperOS"
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(2), 0, dp(14))
        })

        diag = TextView(this).apply {
            textSize = 13f
            setTextColor(body)
            typeface = Typeface.MONOSPACE
            setLineSpacing(0f, 1.2f)
            setBackgroundColor(Color.parseColor("#121A22"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        col.addView(diag, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        statusLine = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#8FD3FF"))
            setPadding(dp(2), dp(10), dp(2), dp(2))
        }
        col.addView(statusLine)

        deviceLine = TextView(this).apply {
            textSize = 11f
            setTextColor(muted)
            setPadding(dp(2), dp(2), dp(2), dp(6))
        }
        col.addView(deviceLine)

        fun section(label: String) {
            col.addView(TextView(this).apply {
                text = label
                textSize = 11f
                letterSpacing = 0.08f
                setTextColor(muted)
                setPadding(dp(2), dp(18), dp(2), dp(2))
            })
        }

        fun action(label: String, primary: Boolean = false, onClick: () -> Unit) {
            val b = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 14.5f
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(
                    if (primary) Color.parseColor("#1565C0") else Color.parseColor("#243447")
                )
                minHeight = 0
                minimumHeight = 0
                setPadding(dp(14), dp(11), dp(14), dp(11))
                setOnClickListener { onClick() }
            }
            col.addView(b, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) })
        }

        fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

        section("PERMISOS")
        action("1 · Ventana flotante") {
            if (DeviceHealth.overlayAllowed(this)) toast("ventana flotante ya concedida")
            else HyperOs.openOverlay(this)
        }
        action("2 · Accesibilidad") {
            HyperOs.openAccessibility(this)
            toast("Activá fcauto. Si el interruptor está gris: ⋮ → Permitir ajustes restringidos")
        }

        section("CAPTURA Y CONTROL")
        action("3 · Captura + arrancar", primary = true) {
            if (!DeviceHealth.overlayAllowed(this)) {
                toast("Primero concedé la ventana flotante (paso 1): sin el panel no podés controlar el bot")
                HyperOs.openOverlay(this)
                return@action
            }
            if (!DeviceHealth.accessibilityConnected()) {
                toast("Aviso: accesibilidad no conectada; el bot no podrá tocar la pantalla hasta activarla")
            }
            val mgr = getSystemService(MediaProjectionManager::class.java)
            startActivityForResult(mgr.createScreenCaptureIntent(), reqProjection)
        }
        action("4 · Calibrar controles y equipos") {
            if (!CaptureService.active) {
                toast("Primero iniciá la captura y entrá al partido")
                return@action
            }
            startActivity(Intent(this, CalibrationActivity::class.java))
        }
        action("5 · Editor de plantillas (lobby, resultado, pausa)") {
            if (!CaptureService.active) {
                toast("Primero iniciá la captura y poné en pantalla el botón que querés detectar")
                return@action
            }
            val frame = CaptureService.latest?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
            if (frame == null) {
                toast("Todavía no hay frame de captura")
                return@action
            }
            Fsm.autoEnabled = false
            BotEngine.instance?.dropInput()
            TemplateEditorActivity.frozenFrame = frame
            startActivity(Intent(this, TemplateEditorActivity::class.java))
        }
        action("Reiniciar muestras de equipo") {
            com.smith.fcauto.perception.TeamClassifier(this).clear()
            toast("Muestras de equipo borradas. Volvé a calibrar equipos (3 muestras propias y 3 rivales).")
        }
        action("Grabar capturas para entrenar el modelo (ON/OFF)") {
            val on = com.smith.fcauto.dataset.DatasetRecorder.toggle(this)
            val dir = com.smith.fcauto.dataset.DatasetRecorder.dir(this)
            if (on) toast("Grabando ~2 fps en ${dir.absolutePath}. Se detiene solo a los ${com.smith.fcauto.dataset.DatasetRecorder.MAX_FRAMES} frames.")
            else toast("Grabación detenida. ${com.smith.fcauto.dataset.DatasetRecorder.count} frames en ${dir.absolutePath}")
        }

        if (HyperOs.isXiaomiFamily()) {
            section("HYPEROS / MIUI · INTERRUPTORES OCULTOS")
            action("Autostart (inicio automático)") {
                if (!HyperOs.openAutostart(this)) {
                    toast("Este HyperOS no expone Autostart: buscalo en Ajustes → Apps → fcauto")
                    HyperOs.openAppDetails(this)
                } else {
                    toast("Activá el Autostart de fcauto")
                }
            }
            action("Batería → Sin restricciones") {
                if (!HyperOs.openBattery(this)) {
                    toast("Buscá fcauto en Ajustes → Batería y elegí Sin restricciones")
                    HyperOs.requestIgnoreBattery(this)
                } else {
                    toast("Elegí Sin restricciones para fcauto")
                }
            }
            action("Otros permisos (fondo / ventanas emergentes)") {
                if (!HyperOs.openOtherPermissions(this)) {
                    toast("Buscá fcauto en Ajustes → Apps → Otros permisos")
                    HyperOs.openAppDetails(this)
                } else {
                    toast("Permití ventanas emergentes en segundo plano / mientras se ejecuta en fondo")
                }
            }
        } else {
            section("BATERÍA")
            action("Batería sin restricciones") { HyperOs.requestIgnoreBattery(this) }
        }

        section("CÓMO SOBREVIVE EN HYPEROS")
        col.addView(TextView(this).apply {
            text = "HyperOS mata apps en segundo plano y, al hacerlo, también apaga la accesibilidad.\n\n" +
                "1. Si el interruptor de accesibilidad sale gris al instalarlo a mano: Ajustes → Apps → fcauto → ⋮ → Permitir ajustes restringidos.\n\n" +
                "2. En fcauto: ventana flotante, accesibilidad, Autostart ON, Batería → Sin restricciones y Otros permisos → ventanas emergentes en segundo plano.\n\n" +
                "3. En Recientes, deslizá la tarjeta de fcauto hacia abajo para bloquearla; no la cierres con la papelera.\n\n" +
                "4. Iniciá la captura desde fcauto y volvé al juego. Si el sistema apaga la accesibilidad, el panel y la notificación te avisan: reactivala en fcauto y pulsá AUTO ON."
            textSize = 13f
            setTextColor(muted)
            setLineSpacing(0f, 1.15f)
            setPadding(dp(2), dp(8), dp(2), dp(4))
        })

        setContentView(root)
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, bars.top, 0, bars.bottom)
                insets
            }
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), reqNotif) }
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        main.removeCallbacks(ticker)
        main.postDelayed(ticker, 800L)
    }

    override fun onPause() {
        main.removeCallbacks(ticker)
        super.onPause()
    }

    private fun refresh() {
        if (!::diag.isInitialized) return

        val overlay = DeviceHealth.overlayAllowed(this)
        val accEnabled = DeviceHealth.accessibilityEnabled(this)
        val accConnected = DeviceHealth.accessibilityConnected()
        val battery = DeviceHealth.ignoresBatteryOptimizations(this)
        val capture = CaptureService.active
        val warning = CaptureService.warning
        val error = CaptureService.lastError

        val sb = StringBuilder()
        fun row(state: String, label: String) {
            sb.append(state.padEnd(7)).append(label).append('\n')
        }
        row(if (overlay) "OK" else "FALTA", "ventana flotante")
        when {
            accEnabled && accConnected -> row("OK", "accesibilidad conectada")
            accEnabled -> row("...", "accesibilidad activada, esperando conexión")
            else -> row("FALTA", "accesibilidad")
        }
        row(
            if (battery) "OK" else "FALTA",
            if (battery) "batería sin restricciones (Android)" else "batería optimizada por Android"
        )
        row(if (capture) "OK" else "--", if (capture) "captura activa" else "captura detenida")
        val tplCount = runCatching { com.smith.fcauto.templates.TemplateStore.load(this).size }.getOrDefault(0)
        row(if (tplCount > 0) "OK" else "--", "$tplCount plantillas de menú/pausa guardadas")
        val teamsOk = com.smith.fcauto.perception.TeamClassifier(this).hasProfiles()
        row(if (teamsOk) "OK" else "--", if (teamsOk) "equipos calibrados (histograma)" else "equipos sin calibrar")
        val ds = com.smith.fcauto.dataset.DatasetRecorder
        row(
            if (ds.enabled) "REC" else "--",
            "dataset para entrenar: ${ds.count}/${ds.MAX_FRAMES}" + (ds.lastError?.let { " · $it" } ?: "")
        )
        diag.text = sb.toString().trimEnd()

        when {
            error != null -> {
                statusLine.text = "Error: $error"
                statusLine.setTextColor(Color.parseColor("#FFB4A8"))
            }
            warning != null -> {
                statusLine.text = "Aviso: $warning"
                statusLine.setTextColor(Color.parseColor("#FFB4A8"))
            }
            capture -> {
                statusLine.text = "Capturando. Panel flotante activo · ${Fsm.status}"
                statusLine.setTextColor(Color.parseColor("#8FD3FF"))
            }
            else -> {
                statusLine.text = "Listo. Seguí los pasos 1, 2 y 3."
                statusLine.setTextColor(Color.parseColor("#8FD3FF"))
            }
        }

        val rom = if (HyperOs.isXiaomiFamily()) " · HyperOS/MIUI" else ""
        deviceLine.text = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}$rom · fcauto 1.3"
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != reqProjection) return
        if (resultCode != RESULT_OK || data == null) {
            Toast.makeText(this, "Captura cancelada", Toast.LENGTH_SHORT).show()
            return
        }

        // Android 14+: el servicio arranca en foreground y recién ahí pide
        // getMediaProjection. Acá solo se le pasa el consentimiento.
        val svc = Intent(this, CaptureService::class.java)
            .putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode)
            .putExtra(CaptureService.EXTRA_RESULT_DATA, data)
        startForegroundService(svc)
        startForegroundService(Intent(this, OverlayService::class.java))

        val bot = BotEngine.instance ?: BotEngine(this).also { it.start() }
        CaptureService.sink = { frame -> bot.offer(frame) }

        statusLine.text = "Iniciando captura…"
        statusLine.setTextColor(Color.parseColor("#8FD3FF"))
        main.postDelayed({ refresh() }, 900L)
    }
}
