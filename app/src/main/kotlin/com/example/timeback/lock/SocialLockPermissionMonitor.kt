package com.example.timeback.lock

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

data class SocialLockPermissionStatus(
    val accessibilityEnabled: Boolean = false,
    val overlayEnabled: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
) {
    val allRequiredGranted: Boolean get() = accessibilityEnabled && overlayEnabled
}

/**
 * Monitors required App Lock system permissions (Accessibility Service + Display over other apps)
 * plus optional OEM battery guidance so dropped permissions trigger immediate in-app warnings.
 */
object SocialLockPermissionMonitor {

    fun checkStatus(context: Context): SocialLockPermissionStatus {
        val appContext = context.applicationContext
        return SocialLockPermissionStatus(
            accessibilityEnabled = isAccessibilityServiceEnabled(appContext),
            overlayEnabled = Settings.canDrawOverlays(appContext),
            batteryOptimizationIgnored = isBatteryOptimizationIgnored(appContext),
        )
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(context, TimebackAppLockAccessibilityService::class.java)
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val activeMatch = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any { info ->
                val svc = info.resolveInfo?.serviceInfo ?: return@any false
                svc.packageName == context.packageName && svc.name == expectedComponent.className
            } ?: false
        if (activeMatch) return true

        val enabled = Settings.Secure.getInt(
            context.contentResolver,
            Settings.Secure.ACCESSIBILITY_ENABLED,
            0,
        ) == 1
        if (!enabled) return false

        val flatFull = expectedComponent.flattenToString()
        val flatShort = expectedComponent.flattenToShortString()
        val rawServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false

        return rawServices.split(':').any { entry ->
            val trimmed = entry.trim()
            trimmed.equals(flatFull, ignoreCase = true) || trimmed.equals(flatShort, ignoreCase = true)
        }
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun buildAccessibilitySettingsIntent(): Intent {
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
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

    fun buildAppDetailsSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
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
