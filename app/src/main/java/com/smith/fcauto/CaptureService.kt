package com.smith.fcauto

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Display
import com.smith.fcauto.bot.BotEngine
import com.smith.fcauto.dataset.DatasetRecorder
import com.smith.fcauto.device.DeviceHealth
import java.nio.ByteBuffer

/**
 * MediaProjection + ImageReader. En Android 14+ el servicio debe estar en
 * foreground con tipo mediaProjection ANTES de getMediaProjection, y hay que
 * registrar el callback antes de createVirtualDisplay. HyperOS 2/3 corre
 * sobre Android 14/15, así que ese orden es obligatorio.
 */
class CaptureService : Service() {

    companion object {
        const val CH = "fcauto_estado"
        const val NOTIF_ID = 1
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        @Volatile var active = false
        @Volatile var warning: String? = null
        @Volatile var lastError: String? = null
        @Volatile var latest: Bitmap? = null
        @Volatile var sink: ((Bitmap) -> Unit)? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val nm by lazy { getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }

    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: Thread? = null
    private var displayListener: DisplayManager.DisplayListener? = null

    @Volatile private var running = false
    private var w = 0
    private var h = 0
    private var dpi = 0
    private var lastNotif = ""

    private val healthTick = object : Runnable {
        override fun run() {
            if (!active) return
            refreshHealth()
            main.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm.createNotificationChannel(
            NotificationChannel(CH, "Estado de fcauto", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Captura y estado del bot"
                setShowBadge(false)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundWith("iniciando captura…")

        @Suppress("DEPRECATION")
        val resultData = intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            fail("sin consentimiento de captura")
            return START_NOT_STICKY
        }

        // Reintento: soltar la sesión anterior sin matar el motor ni el panel.
        if (active || projection != null || reader != null || worker != null) {
            releaseCapture(keepEngine = true)
        }
        lastError = null
        warning = null
        OverlayService.instance?.setWarning(null)

        val mgr = getSystemService(MediaProjectionManager::class.java)
        val mp = try {
            mgr.getMediaProjection(resultCode, resultData)
        } catch (t: Throwable) {
            fail("MediaProjection: ${t.javaClass.simpleName}")
            return START_NOT_STICKY
        }
        projection = mp

        val cb = object : MediaProjection.Callback() {
            override fun onStop() {
                main.post {
                    if (projection === mp) stopEverything("captura detenida por el sistema")
                }
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                main.post {
                    if (projection === mp && active) resizeCapture(width, height)
                }
            }
        }
        projectionCallback = cb
        try {
            mp.registerCallback(cb, main)
        } catch (t: Throwable) {
            fail("callback de captura: ${t.javaClass.simpleName}")
            return START_NOT_STICKY
        }

        val dm = resources.displayMetrics
        try {
            startDisplay(mp, dm.widthPixels, dm.heightPixels, dm.densityDpi)
        } catch (t: Throwable) {
            fail("captura: ${t.javaClass.simpleName}: ${t.message}")
            return START_NOT_STICKY
        }

        active = true
        Fsm.status = "capturando"
        registerDisplayListenerIfNeeded()
        refreshHealth()
        main.removeCallbacks(healthTick)
        main.postDelayed(healthTick, 1000L)
        return START_NOT_STICKY
    }

    private fun startDisplay(mp: MediaProjection, width: Int, height: Int, density: Int) {
        w = width
        h = height
        dpi = density

        val r = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        reader = r
        display = mp.createVirtualDisplay(
            "fcauto", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            r.surface, null, null
        )

        running = true
        worker = Thread({ pump(r, width, height) }, "fc-capture").also { it.start() }
    }

    private fun pump(r: ImageReader, width: Int, height: Int) {
        var bufA: Bitmap? = null
        var bufB: Bitmap? = null
        var flip = false
        var packed: ByteArray? = null

        while (running) {
            val img = try {
                r.acquireLatestImage()
            } catch (_: Throwable) {
                null
            }
            if (img == null) {
                try {
                    Thread.sleep(2)
                } catch (_: InterruptedException) {
                    break
                }
                continue
            }

            try {
                val bmp = if (!flip) {
                    bufA ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bufA = it }
                } else {
                    bufB ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bufB = it }
                }
                flip = !flip

                val plane = img.planes[0]
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val rowBytes = width * pixelStride

                if (rowStride == rowBytes) {
                    bmp.copyPixelsFromBuffer(plane.buffer)
                } else {
                    // rowStride con padding: copiar fila por fila o la imagen sale torcida
                    val need = rowBytes * height
                    val buf = packed?.takeIf { it.size == need } ?: ByteArray(need).also { packed = it }
                    val src = plane.buffer
                    var off = 0
                    for (row in 0 until height) {
                        src.position(row * rowStride)
                        src.get(buf, off, rowBytes)
                        off += rowBytes
                    }
                    bmp.copyPixelsFromBuffer(ByteBuffer.wrap(buf))
                }

                latest = bmp
                sink?.invoke(bmp)
                DatasetRecorder.maybeSave(applicationContext, bmp)
            } catch (t: Throwable) {
                Fsm.status = "error captura: ${t.javaClass.simpleName}"
                try {
                    Thread.sleep(20)
                } catch (_: InterruptedException) {
                    break
                }
            } finally {
                runCatching { img.close() }
            }
        }
    }

    /** Rotación / cambio de resolución: el mismo MediaProjection no puede crear otro VirtualDisplay. */
    private fun resizeCapture(nw: Int, nh: Int) {
        if (!active || nw <= 0 || nh <= 0) return
        if (nw == w && nh == h) return
        val v = display ?: return
        val oldReader = reader

        running = false
        worker?.let { runCatching { it.join(500) } }
        worker = null

        try {
            val nr = ImageReader.newInstance(nw, nh, PixelFormat.RGBA_8888, 3)
            v.resize(nw, nh, dpi)
            v.setSurface(nr.surface)
            reader = nr
            w = nw
            h = nh

            runCatching { oldReader?.setOnImageAvailableListener(null, null) }
            runCatching { oldReader?.close() }

            running = true
            worker = Thread({ pump(nr, nw, nh) }, "fc-capture").also { it.start() }
            refreshHealth()
        } catch (t: Throwable) {
            Fsm.status = "error rotación: ${t.javaClass.simpleName}"
        }
    }

    private fun registerDisplayListenerIfNeeded() {
        if (Build.VERSION.SDK_INT >= 34) return
        val dm = getSystemService(DisplayManager::class.java)
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY || !active) return
                val metrics = resources.displayMetrics
                if (metrics.widthPixels != w || metrics.heightPixels != h) {
                    main.post { resizeCapture(metrics.widthPixels, metrics.heightPixels) }
                }
            }
        }
        runCatching { dm.registerDisplayListener(l, main) }
        displayListener = l
    }

    private fun unregisterDisplayListener() {
        val l = displayListener ?: return
        displayListener = null
        runCatching { getSystemService(DisplayManager::class.java).unregisterDisplayListener(l) }
    }

    private fun refreshHealth() {
        val accEnabled = DeviceHealth.accessibilityEnabled(this)
        val accConnected = DeviceHealth.accessibilityConnected()
        val overlay = DeviceHealth.overlayAllowed(this)
        val warn = when {
            !accEnabled -> "Accesibilidad apagada: abrí fcauto y activala"
            !accConnected -> "Accesibilidad sin conexión: revisá fcauto"
            !overlay -> "Permiso de ventana flotante revocado"
            else -> null
        }
        warning = warn
        if (warn != null) {
            if (Fsm.autoEnabled) {
                Fsm.autoEnabled = false
                Fsm.status = "pausado"
                BotEngine.instance?.dropInput()
            }
        }
        OverlayService.instance?.setWarning(warn)
        updateNotif(warn ?: "${Fsm.status} · ${"%.0f".format(Fsm.fps)} fps")
    }

    private fun releaseCapture(keepEngine: Boolean) {
        main.removeCallbacks(healthTick)
        active = false
        running = false
        worker?.let { runCatching { it.join(500) } }
        worker = null
        unregisterDisplayListener()

        val r = reader
        val v = display
        reader = null
        display = null
        runCatching { r?.setOnImageAvailableListener(null, null) }
        runCatching { v?.release() }
        runCatching { r?.close() }

        val cb = projectionCallback
        val mp = projection
        projectionCallback = null
        projection = null
        if (mp != null && cb != null) runCatching { mp.unregisterCallback(cb) }
        if (mp != null) runCatching { mp.stop() }

        latest = null
        warning = null
        if (!keepEngine) {
            Fsm.autoEnabled = false
            Fsm.status = "detenido"
            BotEngine.instance?.stop()
        }
        OverlayService.instance?.setWarning(null)
    }

    private fun stopEverything(message: String?) {
        if (message != null) {
            lastError = message
            Fsm.status = "error: $message"
        }
        releaseCapture(keepEngine = false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        runCatching { stopService(Intent(this, OverlayService::class.java)) }
    }

    private fun fail(message: String) {
        lastError = message
        warning = message
        Fsm.status = "error: $message"
        releaseCapture(keepEngine = false)
        OverlayService.instance?.setWarning(message)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(healthTick)
        releaseCapture(keepEngine = false)
        runCatching { stopService(Intent(this, OverlayService::class.java)) }
        super.onDestroy()
    }

    private fun startForegroundWith(text: String) {
        lastNotif = text
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notif(text), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif(text))
        }
    }

    private fun updateNotif(text: String) {
        if (text == lastNotif) return
        lastNotif = text
        runCatching { nm.notify(NOTIF_ID, notif(text)) }
    }

    private fun notif(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = Notification.Builder(this, CH)
            .setContentTitle("fcauto")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build()
    }
}
