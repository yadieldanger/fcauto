package com.smith.fcauto.templates

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

enum class TemplateMode(val label: String, val wire: String) {
    MENU("Menú / lobby (menos de 6 jugadores)", "menu"),
    MATCH("Durante el partido (pausa, entretiempo...)", "match");

    companion object {
        fun from(wire: String?): TemplateMode = entries.firstOrNull { it.wire == wire } ?: MENU
    }
}

enum class TemplateAction(val label: String, val wire: String) {
    TAP("Tocar el botón (centro del recuadro)", "tap"),
    PAUSE("Solo pausar el bot mientras se vea", "pause");

    companion object {
        fun from(wire: String?): TemplateAction = entries.firstOrNull { it.wire == wire } ?: TAP
    }
}

data class TemplateRule(
    val id: String,
    val name: String,
    val mode: TemplateMode,
    val action: TemplateAction,
    val tapX: Float,
    val tapY: Float,
    val cooldownMs: Long,
    val threshold: Float
)

/** Plantillas creadas desde el teléfono: PNG en filesDir + reglas en SharedPreferences. */
object TemplateStore {

    private const val PREFS = "fcauto_tpl"
    private const val KEY = "rules_v1"
    private const val DIR = "tpl_rules"
    const val VERSION = 1

    @Volatile var version = 0
        private set

    fun dir(ctx: Context): File = File(ctx.applicationContext.filesDir, DIR).apply { mkdirs() }

    fun png(ctx: Context, id: String): File = File(dir(ctx), "$id.png")

    @Synchronized
    fun load(ctx: Context): List<TemplateRule> {
        val raw = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<TemplateRule>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.getString("id")
                if (!png(ctx, id).exists()) continue
                out += TemplateRule(
                    id = id,
                    name = o.optString("name", "plantilla"),
                    mode = TemplateMode.from(o.optString("mode")),
                    action = TemplateAction.from(o.optString("action")),
                    tapX = o.optDouble("tapX", 0.5).toFloat(),
                    tapY = o.optDouble("tapY", 0.5).toFloat(),
                    cooldownMs = o.optLong("cooldownMs", 4000L),
                    threshold = o.optDouble("threshold", 0.82).toFloat()
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(ctx: Context, rules: List<TemplateRule>) {
        val arr = JSONArray()
        for (r in rules) {
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("name", r.name)
                put("mode", r.mode.wire)
                put("action", r.action.wire)
                put("tapX", r.tapX.toDouble())
                put("tapY", r.tapY.toDouble())
                put("cooldownMs", r.cooldownMs)
                put("threshold", r.threshold.toDouble())
            })
        }
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
        version++
    }

    @Synchronized
    fun add(ctx: Context, rule: TemplateRule, template: Bitmap): Boolean {
        val ok = runCatching {
            FileOutputStream(png(ctx, rule.id)).use { fos ->
                template.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
        }.getOrDefault(false)
        if (!ok) return false
        save(ctx, load(ctx) + rule)
        return true
    }

    @Synchronized
    fun remove(ctx: Context, id: String) {
        runCatching { png(ctx, id).delete() }
        save(ctx, load(ctx).filterNot { it.id == id })
    }

    @Synchronized
    fun clear(ctx: Context) {
        runCatching { dir(ctx).listFiles()?.forEach { it.delete() } }
        save(ctx, emptyList())
    }

    fun bitmap(ctx: Context, id: String): Bitmap? =
        runCatching { BitmapFactory.decodeFile(png(ctx, id).absolutePath) }.getOrNull()

    fun newId(): String = "r" + System.currentTimeMillis().toString(36) + (1000..9999).random()
}
