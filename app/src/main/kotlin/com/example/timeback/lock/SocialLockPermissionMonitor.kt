package com.example.timeback.lock

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import com.example.timeback.data.AndroidUsageSource

data class SocialLockPermissionStatus(
    val usageAccessEnabled: Boolean = false,
    val overlayEnabled: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
) {
    val allRequiredGranted: Boolean get() = usageAccessEnabled && overlayEnabled
}

/**
 * Monitors required App Lock permissions (Usage Access + Display over other apps)
 * plus optional battery optimization guidance without requiring Accessibility Service.
 */
object SocialLockPermissionMonitor {

    fun checkStatus(context: Context): SocialLockPermissionStatus {
        val appContext = context.applicationContext
        return SocialLockPermissionStatus(
            usageAccessEnabled = AndroidUsageSource(appContext).hasUsageAccess(),
            overlayEnabled = Settings.canDrawOverlays(appContext),
            batteryOptimizationIgnored = isBatteryOptimizationIgnored(appContext),
        )
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun buildUsageAccessSettingsIntent(): Intent {
        return Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildOverlayPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildBatteryOptimizationSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
