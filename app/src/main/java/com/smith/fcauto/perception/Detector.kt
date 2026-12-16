package com.smith.fcauto.perception

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.max
import kotlin.math.min

enum class ObjClass(val id: Int) { PLAYER(0), BALL(32) }

data class Det(
    val cls: ObjClass, val score: Float,
    val x1: Float, val y1: Float, val x2: Float, val y2: Float
) {
    val cx: Float get() = (x1 + x2) * 0.5f
    val cy: Float get() = (y1 + y2) * 0.5f
    val w: Float get() = x2 - x1
    val h: Float get() = y2 - y1
}

/**
 * YOLOv8/11 float32 TFLite crudo. Input [1,640,640,3] normalizado /255.
 * Output [1,84,8400] canal-primero o [1,8400,84] ancla-primero.
 */
class Detector(ctx: Context, modelAsset: String = "yolo11n.tflite") {

    companion object {
        const val SIZE = 640
        const val SCORE_MIN = 0.35f
        const val IOU_MAX = 0.45f
        const val PAD = 114
    }

    private val interp: Interpreter
    private val inBuf: ByteBuffer
    private val outBuf: ByteBuffer
    private val flat: FloatArray
    private val channels: Int
    private val anchors: Int
    private val channelMajor: Boolean

    // Reusados en cada frame: en un Redmi la basura de 1,6 MB por frame hace GC y tirones.
    private val lbBmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    private val lbCanvas = Canvas(lbBmp)
    private val lbPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val px = IntArray(SIZE * SIZE)

    init {
        val afd = ctx.assets.openFd(modelAsset)
        interp = FileInputStream(afd.fileDescriptor).use { fis ->
            val mapped = fis.channel.map(
                FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength
            )
            Interpreter(mapped, Interpreter.Options().apply { setNumThreads(4) })
        }
        val outShape = interp.getOutputTensor(0).shape()
        channelMajor = outShape[1] < outShape[2]
        channels = if (channelMajor) outShape[1] else outShape[2]
        anchors = if (channelMajor) outShape[2] else outShape[1]

        inBuf = ByteBuffer.allocateDirect(SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
        outBuf = ByteBuffer.allocateDirect(channels * anchors * 4).order(ByteOrder.nativeOrder())
        flat = FloatArray(channels * anchors)
    }

    fun detect(frame: Bitmap): List<Det> {
        val lb = letterbox(frame)

        lb.bmp.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)

        inBuf.rewind()
        for (p in px) {
            inBuf.putFloat(((p shr 16) and 0xFF) / 255f)
            inBuf.putFloat(((p shr 8) and 0xFF) / 255f)
            inBuf.putFloat((p and 0xFF) / 255f)
        }
        inBuf.rewind()
        outBuf.rewind()
        interp.run(inBuf, outBuf)
        outBuf.rewind()
        outBuf.asFloatBuffer().get(flat)

        val cands = ArrayList<Det>()
        for (a in 0 until anchors) {
            var bestCls: ObjClass? = null
            var bestScore = SCORE_MIN
            for (c in ObjClass.entries) {
                val s = at(4 + c.id, a)
                if (s > bestScore) { bestScore = s; bestCls = c }
            }
            val cls = bestCls ?: continue

            val cx = at(0, a)
            val cy = at(1, a)
            val w = at(2, a)
            val h = at(3, a)
            val x1 = ((cx - w / 2 - lb.padX) / lb.scale).coerceIn(0f, frame.width.toFloat())
            val y1 = ((cy - h / 2 - lb.padY) / lb.scale).coerceIn(0f, frame.height.toFloat())
            val x2 = ((cx + w / 2 - lb.padX) / lb.scale).coerceIn(0f, frame.width.toFloat())
            val y2 = ((cy + h / 2 - lb.padY) / lb.scale).coerceIn(0f, frame.height.toFloat())
            cands += Det(cls, bestScore, x1, y1, x2, y2)
        }
        return nms(cands)
    }

    private fun at(c: Int, a: Int): Float =
        if (channelMajor) flat[c * anchors + a] else flat[a * channels + c]

    private class Letterboxed(
        val bmp: Bitmap, val scale: Float, val padX: Float, val padY: Float
    )

    private fun letterbox(src: Bitmap): Letterboxed {
        val scale = min(SIZE.toFloat() / src.width, SIZE.toFloat() / src.height)
        val nw = (src.width * scale).toInt()
        val nh = (src.height * scale).toInt()
        val padX = (SIZE - nw) / 2f
        val padY = (SIZE - nh) / 2f

        lbCanvas.drawColor(Color.rgb(PAD, PAD, PAD))
        lbCanvas.drawBitmap(
            src, null, RectF(padX, padY, padX + nw, padY + nh),
            lbPaint
        )
        return Letterboxed(lbBmp, scale, padX, padY)
    }

    private fun nms(cands: List<Det>): List<Det> {
        val rest = cands.sortedByDescending { it.score }.toMutableList()
        val keep = ArrayList<Det>()
        while (rest.isNotEmpty()) {
            val best = rest.removeAt(0)
            keep += best
            rest.removeAll { it.cls == best.cls && iou(best, it) > IOU_MAX }
        }
        return keep
    }

    private fun iou(a: Det, b: Det): Float {
        val ix1 = max(a.x1, b.x1)
        val iy1 = max(a.y1, b.y1)
        val ix2 = min(a.x2, b.x2)
        val iy2 = min(a.y2, b.y2)
        val iw = max(0f, ix2 - ix1)
        val ih = max(0f, iy2 - iy1)
        val inter = iw * ih
        return inter / (a.w * a.h + b.w * b.h - inter + 1e-6f)
    }
}
