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

        s.ball?.let {
            paint.style = Paint.Style.FILL
            paint.color = Color.YELLOW
            canvas.drawCircle(it.x * sx, it.y * sy, 14f, paint)
        }

        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textSize = 30f
        canvas.drawText("${Fsm.status} · ${"%.0f".format(Fsm.fps)} fps", 24f, 64f, paint)
    }
}
