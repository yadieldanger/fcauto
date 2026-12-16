package com.smith.fcauto.templates

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.smith.fcauto.perception.TemplateMatcher
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Editor de plantillas sobre el último frame del juego.
 * Flujo: arrastrar recuadro sobre el botón → nombre → modo/acción → GUARDAR.
 */
class TemplateEditorActivity : Activity() {

    companion object {
        @Volatile var frozenFrame: Bitmap? = null
    }

    private var frameBmp: Bitmap? = null
    private var pick: PickView? = null
    private var grayFrame: com.smith.fcauto.perception.GrayFrame? = null
    private val matcher = TemplateMatcher()

    private lateinit var nameEdit: EditText
    private lateinit var modeBtn: Button
    private lateinit var actionBtn: Button
    private lateinit var countLine: TextView
    private lateinit var hintLine: TextView

    private var mode = TemplateMode.MENU
    private var action = TemplateAction.TAP

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)

        val bmp = frozenFrame
        frozenFrame = null
        if (bmp == null) {
            Toast.makeText(this, "sin frame: iniciá la captura y probá desde el panel", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        frameBmp = bmp
        grayFrame = runCatching { matcher.frame(bmp) }.getOrNull()

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val pv = PickView(this, bmp)
        pick = pv
        root.addView(pv, FrameLayout.LayoutParams(-1, -1))

        val topHint = TextView(this).apply {
            text = "ARRASTRÁ UN RECUADRO SOBRE EL BOTÓN O ELEMENTO A DETECTAR"
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xB0000000.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            gravity = Gravity.CENTER
        }
        root.addView(topHint, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF010151C.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(10))
        }

        fun btn(label: String, primary: Boolean = false): Button = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12.5f
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(
                if (primary) 0xFF1565C0.toInt() else 0xFF263849.toInt()
            )
            minWidth = 0
            minHeight = 0
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dp(8), dp(6), dp(8), dp(6))
            this@TemplateEditorActivity.apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
        }

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nameEdit = EditText(this).apply {
            hint = "nombre (ej. Reanudar partido)"
            textSize = 13f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#93A4B5"))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            isSingleLine = true
            backgroundTintList = ColorStateList.valueOf(0xFF4FC3F7.toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.5f)
        }
        val testBtn = btn("PROBAR")
        val saveBtn = btn("GUARDAR", primary = true)
        row1.addView(nameEdit)
        row1.addView(testBtn)
        row1.addView(saveBtn)
        panel.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        modeBtn = btn("MODO: MENÚ")
        actionBtn = btn("ACCIÓN: TOCAR")
        val delBtn = btn("BORRAR ÚLTIMA")
        row2.addView(modeBtn)
        row2.addView(actionBtn)
        row2.addView(delBtn)
        panel.addView(row2)

        hintLine = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#93A4B5"))
            setPadding(dp(2), dp(6), dp(2), 0)
        }
        panel.addView(hintLine)

        countLine = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#8FD3FF"))
            setPadding(dp(2), dp(3), dp(2), 0)
        }
        panel.addView(countLine)

        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
        pv.requestFocus()

        modeBtn.setOnClickListener {
            mode = if (mode == TemplateMode.MENU) TemplateMode.MATCH else TemplateMode.MENU
            if (mode == TemplateMode.MENU) action = TemplateAction.TAP
            refreshChoices()
        }
        actionBtn.setOnClickListener {
            if (mode == TemplateMode.MATCH) {
                action = if (action == TemplateAction.TAP) TemplateAction.PAUSE else TemplateAction.TAP
                refreshChoices()
            }
        }
        testBtn.setOnClickListener { testMatch() }
        saveBtn.setOnClickListener { saveTemplate() }
        delBtn.setOnClickListener { deleteLast() }

        refreshChoices()
        refreshCount()
    }

    private fun refreshChoices() {
        modeBtn.text = when (mode) {
            TemplateMode.MENU -> "MODO: MENÚ"
            TemplateMode.MATCH -> "MODO: PARTIDO"
        }
        actionBtn.text = if (mode == TemplateMode.MENU) "ACCIÓN: TOCAR" else when (action) {
            TemplateAction.TAP -> "ACCIÓN: TOCAR"
            TemplateAction.PAUSE -> "ACCIÓN: PAUSAR"
        }
        actionBtn.isEnabled = mode == TemplateMode.MATCH
        actionBtn.alpha = if (mode == TemplateMode.MATCH) 1f else 0.45f
        hintLine.text = when {
            mode == TemplateMode.MENU ->
                "MENÚ: se evalúa con menos de 6 jugadores (lobby, resultado). Al coincidir toca el centro del recuadro."
            action == TemplateAction.TAP ->
                "PARTIDO: mientras se vea el recuadro el bot suelta el joystick y toca el centro (ej. botón Reanudar)."
            else ->
                "PARTIDO: mientras se vea el recuadro el bot queda en pausa y no toca nada (ej. repetición, menú de pausa)."
        }
    }

    private fun refreshCount() {
        val rules = TemplateStore.load(this)
        actionBtn.isEnabled = mode == TemplateMode.MATCH
        val names = rules.take(8).joinToString(", ") { it.name }
        countLine.text = if (rules.isEmpty()) {
            "No hay plantillas guardadas. Creá una: lobby, resultado, Reanudar, pausa..."
        } else {
            "Guardadas (${rules.size}): $names${if (rules.size > 8) "…" else ""}"
        }
    }

    private fun selectionError(rect: Rect?, bmp: Bitmap): String? {
        if (rect == null || rect.width() <= 0 || rect.height() <= 0) return "Arrastrá un recuadro sobre el botón primero"
        if (rect.width() < 24 || rect.height() < 12) return "Recuadro muy chico: marcá el botón completo"
        val fw = max(1, (bmp.width * 0.125f).toInt())
        val fh = max(1, (bmp.height * 0.125f).toInt())
        val tw = max(1, (rect.width() * 0.125f).toInt())
        val th = max(1, (rect.height() * 0.125f).toInt())
        if (tw >= fw || th >= fh) return "Recuadro demasiado grande: recortá solo el botón, no toda la pantalla"
        if (tw < 2 || th < 2) return "Recuadro muy chico para el matcher: agrandalo un poco"
        return null
    }

    private fun testMatch() {
        val bmp = frameBmp ?: return
        val rect = pick?.selection ?: return
        val err = selectionError(rect, bmp)
        if (err != null) {
            Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
            return
        }
        val gray = grayFrame
        if (gray == null) {
            Toast.makeText(this, "no se pudo analizar el frame", Toast.LENGTH_SHORT).show()
            return
        }
        val crop = Bitmap.createBitmap(bmp, rect.left, rect.top, rect.width(), rect.height())
        val score = runCatching { matcher.score(gray, matcher.template(crop)) }.getOrDefault(0f)
        crop.recycle()
        val txt = String.format(Locale.US, "coincidencia %.2f · ", score) +
            if (score >= 0.82f) "OK, se detectaría" else "baja: ajustá el recuadro o probá en otra pantalla"
        Toast.makeText(this, txt, Toast.LENGTH_LONG).show()
    }

    private fun saveTemplate() {
        val bmp = frameBmp ?: return
        val rect = pick?.selection ?: return
        val err = selectionError(rect, bmp)
        if (err != null) {
            Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
            return
        }
        val name = nameEdit.text.toString().trim().ifEmpty { "Plantilla " + (TemplateStore.load(this).size + 1) }
        val rule = TemplateRule(
            id = TemplateStore.newId(),
            name = name,
            mode = mode,
            action = if (mode == TemplateMode.MENU) TemplateAction.TAP else action,
            tapX = (rect.left + rect.width() / 2f) / bmp.width,
            tapY = (rect.top + rect.height() / 2f) / bmp.height,
            cooldownMs = 4000L,
            threshold = 0.82f
        )
        val crop = Bitmap.createBitmap(bmp, rect.left, rect.top, rect.width(), rect.height())
        val ok = TemplateStore.add(this, rule, crop)
        crop.recycle()
        if (!ok) {
            Toast.makeText(this, "no se pudo guardar la plantilla", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Guardada: $name. Ya se usa sin recompilar.", Toast.LENGTH_LONG).show()
        nameEdit.setText("")
        pick?.clearSelection()
        refreshCount()
    }

    private fun deleteLast() {
        val rules = TemplateStore.load(this)
        val last = rules.lastOrNull()
        if (last == null) {
            Toast.makeText(this, "no hay plantillas para borrar", Toast.LENGTH_SHORT).show()
            return
        }
        TemplateStore.remove(this, last.id)
        Toast.makeText(this, "Borrada: ${last.name}", Toast.LENGTH_SHORT).show()
        refreshCount()
    }

    /** Lienzo que muestra el frame con fitCenter (sin deformar) y deja arrastrar el recuadro. */
    private class PickView(ctx: Context, private val bmp: Bitmap) : View(ctx) {

        var selection: Rect? = null
            private set

        private val density = ctx.resources.displayMetrics.density
        private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        private val dimPaint = Paint().apply { color = 0x99000000.toInt() }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF00E5FF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
        }
        private val fill = Paint().apply { color = 0x2200E5FF }
        private val dst = RectF()
        private var scale = 1f
        private var offX = 0f
        private var offY = 0f

        private var startBx = 0f
        private var startBy = 0f
        private var dragging = false

        init {
            isFocusable = true
            isFocusableInTouchMode = true
        }

        private fun layoutImage() {
            val vw = width.toFloat()
            val vh = height.toFloat()
            if (vw <= 0f || vh <= 0f) return
            scale = min(vw / bmp.width, vh / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            offX = (vw - dw) * 0.5f
            offY = (vh - dh) * 0.5f
            dst.set(offX, offY, offX + dw, offY + dh)
        }

        fun clearSelection() {
            selection = null
            dragging = false
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            layoutImage()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(Color.BLACK)
            if (dst.isEmpty) layoutImage()
            canvas.drawBitmap(bmp, null, dst, bmpPaint)

            val sel = selection
            if (sel != null) {
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
                val viewRect = RectF(
                    offX + sel.left * scale, offY + sel.top * scale,
                    offX + sel.right * scale, offY + sel.bottom * scale
                )
                canvas.save()
                canvas.clipRect(viewRect)
                canvas.drawBitmap(bmp, null, dst, bmpPaint)
                canvas.restore()
                canvas.drawRect(viewRect, fill)
                canvas.drawRect(viewRect, border)
            }
        }

        private fun toBitmapX(x: Float): Float = ((x - offX) / scale).coerceIn(0f, bmp.width.toFloat())
        private fun toBitmapY(y: Float): Float = ((y - offY) / scale).coerceIn(0f, bmp.height.toFloat())

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (dst.isEmpty) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent.requestDisallowInterceptTouchEvent(true)
                    dragging = true
                    startBx = toBitmapX(event.x)
                    startBy = toBitmapY(event.y)
                    selection = null
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return true
                    val bx = toBitmapX(event.x)
                    val by = toBitmapY(event.y)
                    val l = min(startBx, bx).toInt().coerceIn(0, bmp.width - 1)
                    val t = min(startBy, by).toInt().coerceIn(0, bmp.height - 1)
                    val r = max(startBx, bx).toInt().coerceIn(l + 1, bmp.width)
                    val b = max(startBy, by).toInt().coerceIn(t + 1, bmp.height)
                    selection = Rect(l, t, r, b)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
