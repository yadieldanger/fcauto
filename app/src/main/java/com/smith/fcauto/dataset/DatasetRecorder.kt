package com.smith.fcauto.dataset

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Graba capturas reales del Redmi para etiquetar y afinar el detector después.
 * No entrena en el teléfono: guarda JPEG a ~2 fps en
 * Android/data/com.smith.fcauto/files/dataset, que después se extraen por USB.
 * Solo se activa a mano desde el panel o Ajustes.
 */
object DatasetRecorder {

    const val MAX_FRAMES = 2500
    private const val INTERVAL_MS = 500L

    @Volatile var enabled = false
        private set
    @Volatile var lastError: String? = null
        private set
    private val saved = AtomicInteger(0)
    private val numbered = AtomicInteger(0)
    private var initialized = false
    private var lastSubmit = 0L
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "fc-dataset").apply { isDaemon = true }
    }

    val count: Int get() = saved.get()

    @Synchronized
    fun setEnabled(ctx: Context, on: Boolean): Boolean {
        val dir = dir(ctx)
        initCount(dir)
        enabled = on && saved.get() < MAX_FRAMES
        lastSubmit = 0L
        lastError = null
        return enabled
    }

    @Synchronized
    fun toggle(ctx: Context): Boolean {
        val on = !enabled
        setEnabled(ctx, on)
        return enabled
    }

    fun dir(ctx: Context): File {
        val app = ctx.applicationContext
        val base = app.getExternalFilesDir(null) ?: app.filesDir
        return File(base, "dataset").apply { mkdirs() }
    }

    @Synchronized
    private fun initCount(dir: File) {
        if (initialized) return
        initialized = true
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") } ?: emptyArray()
        saved.set(files.size)
        numbered.set(files.size)
    }

    /** Llamado desde el hilo de captura; copia el bitmap porque el buffer se reutiliza. */
    fun maybeSave(ctx: Context, frame: Bitmap) {
        if (!enabled) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSubmit < INTERVAL_MS) return
        if (saved.get() >= MAX_FRAMES) {
            enabled = false
            return
        }
        lastSubmit = now
        val copy = runCatching { frame.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: run {
            lastError = "sin memoria para copiar el frame"
            return
        }
        val dir = dir(ctx)
        initCount(dir)
        val index = numbered.incrementAndGet()
        runCatching {
            worker.execute {
                val out = File(dir, "frame_%06d.jpg".format(java.util.Locale.US, index))
                val ok = runCatching {
                    FileOutputStream(out).use { fos ->
                        copy.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                    }
                }.getOrDefault(false)
                copy.recycle()
                if (ok) {
                    val n = saved.incrementAndGet()
                    lastError = null
                    if (n >= MAX_FRAMES) enabled = false
                } else {
                    runCatching { out.delete() }
                    lastError = "no se pudo escribir $out"
                }
            }
        }.onFailure {
            copy.recycle()
            lastError = "cola de guardado ocupada"
        }
    }
}
