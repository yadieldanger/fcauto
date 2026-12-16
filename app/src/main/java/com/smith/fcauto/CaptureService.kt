package com.smith.fcauto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.IBinder
import java.nio.ByteBuffer

class CaptureService : Service() {

    companion object {
        const val CH = "fcauto"
        @Volatile var projection: MediaProjection? = null
        @Volatile var latest: Bitmap? = null
        @Volatile var sink: ((Bitmap) -> Unit)? = null
    }

    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: Thread? = null
    @Volatile private var running = true

    // doble buffer: el frame que procesa la percepción no se pisa con el siguiente
    private var bufA: Bitmap? = null
    private var bufB: Bitmap? = null
    private var flip = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notif())
        val mp = projection ?: return START_NOT_STICKY
        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels

        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        vd = mp.createVirtualDisplay(
            "fcauto", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, null
        )

        running = true
        worker = Thread { pump(w, h) }.also { it.start() }
        return START_STICKY
    }

    private fun pump(w: Int, h: Int) {
        while (running) {
            val img = try { reader?.acquireLatestImage() } catch (_: Exception) { null } ?: continue
            try {
                val bmp = if (!flip) {
                    bufA ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bufA = it }
                } else {
                    bufB ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bufB = it }
                }
                flip = !flip

                val plane = img.planes[0]
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val rowBytes = w * pixelStride

                if (rowStride == rowBytes) {
                    bmp.copyPixelsFromBuffer(plane.buffer)
                } else {
                    // rowStride con padding: copiar fila por fila o la imagen sale torcida
                    val packed = ByteArray(rowBytes * h)
                    val buf = plane.buffer
                    var off = 0
                    for (row in 0 until h) {
                        buf.position(row * rowStride)
                        buf.get(packed, off, rowBytes)
                        off += rowBytes
                    }
                    bmp.copyPixelsFromBuffer(ByteBuffer.wrap(packed))
                }

                latest = bmp
                sink?.invoke(bmp)
            } finally {
                img.close()
            }
        }
    }

    private fun notif(): Notification {
        val ch = NotificationChannel(CH, "capture", NotificationManager.IMPORTANCE_LOW)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        return Notification.Builder(this, CH)
            .setContentTitle("fcauto")
            .setContentText("capturando pantalla")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
    }

    override fun onDestroy() {
        running = false
        worker?.join(500)
        vd?.release()
        reader?.close()
        super.onDestroy()
    }
}
