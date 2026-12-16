package com.smith.fcauto.bot

import android.content.Context

data class Controls(
    val joyCx: Float, val joyCy: Float, val joyR: Float,
    val shootX: Float, val shootY: Float,
    val passX: Float, val passY: Float,
    val sprintX: Float, val sprintY: Float,
    val switchX: Float = 0.72f, val switchY: Float = 0.47f,
    val tackleX: Float = 0.80f, val tackleY: Float = 0.62f,
    val extrasCalibrated: Boolean = false
) {
    companion object {
        fun load(ctx: Context): Controls {
            val p = ctx.getSharedPreferences("fcauto", Context.MODE_PRIVATE)
            return Controls(
                p.getFloat("joyCx", 0.17f), p.getFloat("joyCy", 0.78f), p.getFloat("joyR", 0.10f),
                p.getFloat("shootX", 0.88f), p.getFloat("shootY", 0.70f),
                p.getFloat("passX", 0.76f), p.getFloat("passY", 0.80f),
                p.getFloat("sprintX", 0.90f), p.getFloat("sprintY", 0.87f),
                p.getFloat("switchX", 0.72f), p.getFloat("switchY", 0.47f),
                p.getFloat("tackleX", 0.80f), p.getFloat("tackleY", 0.62f),
                p.getBoolean("extrasCalibrated", false)
            )
        }

        fun save(ctx: Context, c: Controls) {
            ctx.getSharedPreferences("fcauto", Context.MODE_PRIVATE).edit()
                .putFloat("joyCx", c.joyCx).putFloat("joyCy", c.joyCy).putFloat("joyR", c.joyR)
                .putFloat("shootX", c.shootX).putFloat("shootY", c.shootY)
                .putFloat("passX", c.passX).putFloat("passY", c.passY)
                .putFloat("sprintX", c.sprintX).putFloat("sprintY", c.sprintY)
                .putFloat("switchX", c.switchX).putFloat("switchY", c.switchY)
                .putFloat("tackleX", c.tackleX).putFloat("tackleY", c.tackleY)
                .putBoolean("extrasCalibrated", c.extrasCalibrated)
                .apply()
        }
    }
}
