package com.smith.fcauto.device

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Atajos a las pantallas propias de HyperOS / MIUI. No son API pública:
 * cada actividad se intenta y, si el ROM la movió o la cerró, se vuelve
 * a la página de detalles de la app (que siempre existe).
 */
object HyperOs {

    private const val SECURITY = "com.miui.securitycenter"
    private const val POWER = "com.miui.powerkeeper"

    fun isXiaomiFamily(): Boolean {
        val names = listOf(Build.MANUFACTURER, Build.BRAND).map { it.lowercase() }
        if (names.any { it == "xiaomi" || it == "redmi" || it == "poco" || it.contains("xiaomi") }) return true
        val fp = Build.FINGERPRINT.lowercase()
        return fp.contains("xiaomi") || fp.contains("redmi") || fp.contains("hyperos") || fp.contains("miui")
    }

    /** Launcher de inicio automático de MIUI / HyperOS. */
    fun openAutostart(ctx: Context): Boolean = startFirst(ctx, listOf(
        Intent().setComponent(ComponentName(SECURITY, "com.miui.permcenter.autostart.AutoStartManagementActivity")),
        Intent().setComponent(ComponentName(SECURITY, "com.miui.permcenter.autostart.AutoStartActivity")),
        Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT)
    ))

    /** Página de ahorro de batería de esta app (para elegir "Sin restricciones"). */
    fun openBattery(ctx: Context): Boolean {
        val pkg = ctx.packageName
        val label = runCatching { ctx.applicationInfo.loadLabel(ctx.packageManager).toString() }.getOrDefault("fcauto")
        return startFirst(ctx, listOf(
            Intent().setComponent(ComponentName(POWER, "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
                .putExtra("package_name", pkg).putExtra("package_label", label),
            Intent().setComponent(ComponentName(POWER, "com.miui.powerkeeper.ui.HiddenAppsContainerManagementActivity")),
            Intent().setComponent(ComponentName(POWER, "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
        ))
    }

    /** "Otros permisos" de MIUI / HyperOS: ventanas emergentes en segundo plano, etc. */
    fun openOtherPermissions(ctx: Context): Boolean {
        val pkg = ctx.packageName
        return startFirst(ctx, listOf(
            Intent().setComponent(ComponentName(SECURITY, "com.miui.permcenter.permissions.PermissionsEditorActivity"))
                .putExtra("extra_pkgname", pkg),
            Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName(SECURITY, "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", pkg),
            Intent().setComponent(ComponentName(SECURITY, "com.miui.permcenter.permissions.AppPermissionsEditorActivity"))
                .putExtra("extra_pkgname", pkg)
        ))
    }

    /** Página estándar de "Mostrar sobre otras apps"; en Xiaomi suele abrir la propia del ROM. */
    fun openOverlay(ctx: Context): Boolean {
        val ok = runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
        if (!ok) openAppDetails(ctx)
        return ok
    }

    fun openAccessibility(ctx: Context) {
        val ok = runCatching {
            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (!ok) openAppDetails(ctx)
    }

    /** Diálogo estándar de Android para eximir la app de la optimización de batería. */
    fun requestIgnoreBattery(ctx: Context) {
        val ok = runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
        if (!ok) {
            val list = runCatching {
                ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
            if (!list) openAppDetails(ctx)
        }
    }

    fun openAppDetails(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun startFirst(ctx: Context, candidates: List<Intent>): Boolean {
        for (raw in candidates) {
            val intent = Intent(raw).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }
}
