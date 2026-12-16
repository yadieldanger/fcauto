package com.smith.fcauto.bot

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.smith.fcauto.Fsm
import com.smith.fcauto.perception.MatchState

class DebugView(ctx: Context) : View(ctx) {

    @Volatile private var state: MatchState? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun set(s: MatchState?) {
        state = s
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val s = state ?: return
        val sx = width.toFloat() / s.w
        val sy = height.toFloat() / s.h

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        for (p in s.players) {
            paint.color = when (p.team) {
                0 -> Color.GREEN
                1 -> Color.RED
                else -> Color.GRAY
            }
            canvas.drawRect(
                p.det.x1 * sx, p.det.y1 * sy,
                p.det.x2 * sx, p.det.y2 * sy, paint
            )
        }

        paint.style = Paint.Style.FILL
        paint.textSize = (width / 54f).coerceIn(16f, 30f)
        for (p in s.players) {
            paint.color = when (p.team) {
                0 -> Color.GREEN
                1 -> Color.RED
                else -> Color.LTGRAY
            }
            val tag = (if (p.team == 0) "P" else if (p.team == 1) "R" else "?") +
                "%.2f".format(java.util.Locale.US, p.conf)
            canvas.drawText(tag, p.det.x1 * sx, (p.det.y1 * sy - 4f).coerceAtLeast(paint.textSize), paint)
        }

        s.ball?.let {
            paint.style = Paint.Style.FILL
            paint.color = when (it.source) {
                "yolo" -> Color.YELLOW
                "spotter" -> Color.rgb(255, 152, 0)
                else -> Color.CYAN
            }
            canvas.drawCircle(it.x * sx, it.y * sy, 14f, paint)
        }

        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textSize = (width / 34f).coerceIn(22f, 36f)
        canvas.drawText("${Fsm.status} · ${"%.0f".format(Fsm.fps)} fps", 24f, paint.textSize + 20f, paint)
        val b = s.ball
        val bLine = if (b == null) "ball: perdido" else
            "ball: ${b.source} conf=${"%.2f".format(b.conf)} fresh=${b.fresh} v=${"%.0f".format(kotlin.math.hypot(b.vx.toDouble(), b.vy.toDouble()))}px/s"
        canvas.drawText(bLine, 24f, paint.textSize * 2f + 24f, paint)
    }
}
