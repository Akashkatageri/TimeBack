package com.example.timeback.data

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import com.example.timeback.domain.RawEventType
import com.example.timeback.domain.RawUsageEvent

interface UsageSource {
    fun hasUsageAccess(): Boolean
    fun openUsageAccessSettingsIntent(): Intent
    fun queryRawEvents(startMs: Long, endMs: Long): List<RawUsageEvent>
    fun getExcludedPackages(): Set<String>
    fun resolveDisplayName(packageName: String): String
    fun getInstalledUserApps(): List<Pair<String, String>>
    fun isDeviceInteractive(): Boolean
    fun isDeviceLocked(): Boolean
}

class AndroidUsageSource(private val context: Context) : UsageSource {

    private val appContext = context.applicationContext

    override fun hasUsageAccess(): Boolean {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName,
            )
        }
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            appContext.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    override fun openUsageAccessSettingsIntent(): Intent {
        return Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    override fun queryRawEvents(startMs: Long, endMs: Long): List<RawUsageEvent> {
        if (!hasUsageAccess() || endMs <= startMs) return emptyList()
        val usageStatsManager = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyList()
        val usageEvents = usageStatsManager.queryEvents(startMs, endMs) ?: return emptyList()
        val event = UsageEvents.Event()
        val result = mutableListOf<RawUsageEvent>()
        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val mappedType = mapEventType(event.eventType) ?: continue
            result.add(
                RawUsageEvent(
                    timestampMs = event.timeStamp,
                    type = mappedType,
                    packageName = event.packageName.orEmpty(),
                    className = event.className.orEmpty(),
                )
            )
        }
        return result
    }

    private fun mapEventType(eventType: Int): RawEventType? {
        return when (eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> RawEventType.ACTIVITY_RESUMED
            UsageEvents.Event.ACTIVITY_PAUSED -> RawEventType.ACTIVITY_PAUSED
            UsageEvents.Event.ACTIVITY_STOPPED -> RawEventType.ACTIVITY_STOPPED
            EVENT_ACTIVITY_DESTROYED -> RawEventType.ACTIVITY_DESTROYED
            UsageEvents.Event.SCREEN_INTERACTIVE -> RawEventType.SCREEN_INTERACTIVE
            UsageEvents.Event.SCREEN_NON_INTERACTIVE -> RawEventType.SCREEN_NON_INTERACTIVE
            UsageEvents.Event.KEYGUARD_SHOWN -> RawEventType.KEYGUARD_SHOWN
            UsageEvents.Event.KEYGUARD_HIDDEN -> RawEventType.KEYGUARD_HIDDEN
            UsageEvents.Event.DEVICE_SHUTDOWN -> RawEventType.DEVICE_SHUTDOWN
            UsageEvents.Event.DEVICE_STARTUP -> RawEventType.DEVICE_STARTUP
            else -> null
        }
    }

    override fun getExcludedPackages(): Set<String> {
        val excluded = mutableSetOf(
            "com.android.systemui",
            "android",
            "com.android.launcher",
            "com.android.launcher3",
            "com.google.android.apps.nexuslauncher",
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.oppo.launcher",
            "com.oneplus.launcher",
        )
        val pm = appContext.packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(homeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(homeIntent, PackageManager.MATCH_ALL)
        }
        for (info in resolveInfos) {
            info.activityInfo?.packageName?.let { excluded.add(it) }
        }
        return excluded
    }

    override fun resolveDisplayName(packageName: String): String {
        val pm = appContext.packageManager
        return try {
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(appInfo).toString().ifBlank { fallbackName(packageName) }
        } catch (_: Exception) {
            fallbackName(packageName)
        }
    }

    override fun getInstalledUserApps(): List<Pair<String, String>> {
        val pm = appContext.packageManager
        val excluded = getExcludedPackages()
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }
        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg in excluded || pkg == appContext.packageName) return@mapNotNull null
                val label = info.loadLabel(pm).toString().takeIf { it.isNotBlank() } ?: fallbackName(pkg)
                pkg to label
            }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    override fun isDeviceInteractive(): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isInteractive
    }

    override fun isDeviceLocked(): Boolean {
        val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return km.isKeyguardLocked
    }

    private fun fallbackName(packageName: String): String {
        return packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    private companion object {
        // Framework UsageEvents.Event.ACTIVITY_DESTROYED constant (24) omitted from public SDK stubs.
        const val EVENT_ACTIVITY_DESTROYED = 24
    }
}
