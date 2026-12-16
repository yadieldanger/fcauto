package com.smith.fcauto.device

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.smith.fcauto.AutoTouchService

/** Estado real de los permisos que el bot necesita, leído en cada momento (HyperOS los revoca solo). */
object DeviceHealth {

    fun accessibilityEnabled(ctx: Context): Boolean {
        if (AutoTouchService.instance != null) return true
        val am = ctx.getSystemService(AccessibilityManager::class.java) ?: return false
        val expected = ComponentName(ctx, AutoTouchService::class.java)
        val list = runCatching {
            am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        }.getOrNull() ?: return false
        return list.any { info ->
            val si = info.resolveInfo?.serviceInfo ?: return@any false
            ComponentName(si.packageName, si.name) == expected
        }
    }

    fun accessibilityConnected(): Boolean = AutoTouchService.instance != null

    fun overlayAllowed(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    fun ignoresBatteryOptimizations(ctx: Context): Boolean {
        val pm = ctx.getSystemService(PowerManager::class.java) ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(ctx.packageName) }.getOrDefault(false)
    }
}
