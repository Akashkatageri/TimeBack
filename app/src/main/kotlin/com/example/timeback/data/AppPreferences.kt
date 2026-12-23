package com.example.timeback.data

import android.content.Context
import android.content.SharedPreferences
import com.example.timeback.domain.ActiveSessionLease
import com.example.timeback.domain.SocialLockConfig
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.domain.YouTubeLockMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

data class TimebackSettings(
    val consentGrantedAtMs: Long? = null,
    val onboardingCompleted: Boolean = false,
    val demoModeActive: Boolean = false,
    val dailyBudgetMinutes: Int? = null,
    val budgetAlertEnabled: Boolean = false,
    val lastBudgetAlertDate: String? = null,
    val recapRemindersEnabled: Boolean = false,
    val trackingPaused: Boolean = false,
    val lastSyncMs: Long? = null,
    val lastKnownPermissionGranted: Boolean = false,
    val lastPermissionLostMs: Long? = null,
    val lastWallClockMs: Long? = null,
    val lastElapsedRealtimeMs: Long? = null,
    val widgetPrivacyHideNames: Boolean = false,
    val lastWidgetSnapshotDate: String? = null,
    val otaAutoDownloadEnabled: Boolean = false,
    val otaRepoSlug: String = AppPreferences.DEFAULT_OTA_REPO,
    val otaLastCheckedMs: Long? = null,
    val otaDownloadedVersion: String? = null,
    val otaDownloadedApkPath: String? = null,
    val socialLockEnabled: Boolean = false,
    val socialPasswordHash: String? = null,
    val socialHourlyCapMinutes: Int = 10,
    val socialLockedPackages: Set<String> = SocialLockPolicy.DEFAULT_LOCKED_PACKAGES,
    val youtubeLockMode: YouTubeLockMode = YouTubeLockMode.SHORTS_ONLY,
    val chromeSocialGuardEnabled: Boolean = true,
    val socialPasswordResetRequestedAtMs: Long? = null,
    val activeSessionLease: ActiveSessionLease? = null,
) {
    fun toSocialLockConfig(): SocialLockConfig = SocialLockConfig(
        enabled = socialLockEnabled,
        hasPassword = !socialPasswordHash.isNullOrBlank(),
        hourlyCapMinutes = socialHourlyCapMinutes,
        lockedPackages = socialLockedPackages,
        youtubeLockMode = youtubeLockMode,
        chromeSocialGuardEnabled = chromeSocialGuardEnabled,
    )
}

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<TimebackSettings> = _settings.asStateFlow()

    fun current(): TimebackSettings = _settings.value

    private fun readSettings(): TimebackSettings {
        val consent = if (prefs.contains(KEY_CONSENT_AT_MS)) prefs.getLong(KEY_CONSENT_AT_MS, 0L) else null
        val budget = if (prefs.contains(KEY_BUDGET_MIN)) prefs.getInt(KEY_BUDGET_MIN, 0) else null
        val lastSync = if (prefs.contains(KEY_LAST_SYNC_MS)) prefs.getLong(KEY_LAST_SYNC_MS, 0L) else null
        val lostAt = if (prefs.contains(KEY_PERM_LOST_MS)) prefs.getLong(KEY_PERM_LOST_MS, 0L) else null
        val lastWall = if (prefs.contains(KEY_LAST_WALL_MS)) prefs.getLong(KEY_LAST_WALL_MS, 0L) else null
        val lastElapsed = if (prefs.contains(KEY_LAST_ELAPSED_MS)) prefs.getLong(KEY_LAST_ELAPSED_MS, 0L) else null
        val otaChecked = if (prefs.contains(KEY_OTA_LAST_CHECKED_MS)) prefs.getLong(KEY_OTA_LAST_CHECKED_MS, 0L) else null
        val resetRequestedAt = if (prefs.contains(KEY_SOCIAL_RESET_REQUEST_MS)) {
            prefs.getLong(KEY_SOCIAL_RESET_REQUEST_MS, 0L)
        } else null
        val storedPackages = if (prefs.contains(KEY_SOCIAL_LOCKED_PACKAGES)) {
            SocialLockPolicy.filterAllowedCustomPackages(
                prefs.getStringSet(KEY_SOCIAL_LOCKED_PACKAGES, emptySet()).orEmpty()
            )
        } else {
            SocialLockPolicy.DEFAULT_LOCKED_PACKAGES
        }
        val ytMode = prefs.getString(KEY_SOCIAL_YT_MODE, YouTubeLockMode.SHORTS_ONLY.name)
            ?.let { raw -> runCatching { YouTubeLockMode.valueOf(raw) }.getOrNull() }
            ?: YouTubeLockMode.SHORTS_ONLY
        val activeLease = prefs.getString(KEY_SOCIAL_ACTIVE_LEASE_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<ActiveSessionLease>(raw) }.getOrNull()
        }

        return TimebackSettings(
            consentGrantedAtMs = consent,
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
            demoModeActive = prefs.getBoolean(KEY_DEMO_MODE, false),
            dailyBudgetMinutes = budget?.takeIf { it in 1..1440 },
            budgetAlertEnabled = prefs.getBoolean(KEY_BUDGET_ALERT_ENABLED, false),
            lastBudgetAlertDate = prefs.getString(KEY_LAST_BUDGET_ALERT_DATE, null),
            recapRemindersEnabled = prefs.getBoolean(KEY_RECAP_REMINDERS_ENABLED, false),
            trackingPaused = prefs.getBoolean(KEY_TRACKING_PAUSED, false),
            lastSyncMs = lastSync,
            lastKnownPermissionGranted = prefs.getBoolean(KEY_LAST_PERM_GRANTED, false),
            lastPermissionLostMs = lostAt,
            lastWallClockMs = lastWall,
            lastElapsedRealtimeMs = lastElapsed,
            widgetPrivacyHideNames = prefs.getBoolean(KEY_WIDGET_PRIVACY_HIDE_NAMES, false),
            lastWidgetSnapshotDate = prefs.getString(KEY_WIDGET_SNAPSHOT_DATE, null),
            otaAutoDownloadEnabled = prefs.getBoolean(KEY_OTA_AUTO_DOWNLOAD, false),
            otaRepoSlug = prefs.getString(KEY_OTA_REPO_SLUG, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_OTA_REPO,
            otaLastCheckedMs = otaChecked,
            otaDownloadedVersion = prefs.getString(KEY_OTA_DOWNLOADED_VERSION, null),
            otaDownloadedApkPath = prefs.getString(KEY_OTA_DOWNLOADED_APK_PATH, null),
            socialLockEnabled = prefs.getBoolean(KEY_SOCIAL_LOCK_ENABLED, false),
            socialPasswordHash = prefs.getString(KEY_SOCIAL_PASSWORD_HASH, null),
            socialHourlyCapMinutes = prefs.getInt(KEY_SOCIAL_HOURLY_CAP_MIN, 10).let { if (it <= 5) 5 else 10 },
            socialLockedPackages = storedPackages,
            youtubeLockMode = ytMode,
            chromeSocialGuardEnabled = prefs.getBoolean(KEY_SOCIAL_CHROME_GUARD_ENABLED, true),
            socialPasswordResetRequestedAtMs = resetRequestedAt,
            activeSessionLease = activeLease,
        )
    }

    fun update(transform: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(transform).apply()
        _settings.value = readSettings()
    }

    fun saveActiveLease(lease: ActiveSessionLease?) {
        update {
            if (lease == null) {
                remove(KEY_SOCIAL_ACTIVE_LEASE_JSON)
            } else {
                putString(KEY_SOCIAL_ACTIVE_LEASE_JSON, json.encodeToString(lease))
            }
        }
    }

    fun clearAll() {
        prefs.edit().clear().apply()
        _settings.value = readSettings()
    }

    companion object {
        private const val PREFS_NAME = "timeback_prefs"
        const val KEY_CONSENT_AT_MS = "consent_at_ms"
        const val KEY_ONBOARDING_DONE = "onboarding_done"
        const val KEY_DEMO_MODE = "demo_mode"
        const val KEY_BUDGET_MIN = "budget_min"
        const val KEY_BUDGET_ALERT_ENABLED = "budget_alert_enabled"
        const val KEY_LAST_BUDGET_ALERT_DATE = "last_budget_alert_date"
        const val KEY_RECAP_REMINDERS_ENABLED = "recap_reminders_enabled"
        const val KEY_TRACKING_PAUSED = "tracking_paused"
        const val KEY_LAST_SYNC_MS = "last_sync_ms"
        const val KEY_LAST_PERM_GRANTED = "last_perm_granted"
        const val KEY_PERM_LOST_MS = "perm_lost_ms"
        const val KEY_LAST_WALL_MS = "last_wall_ms"
        const val KEY_LAST_ELAPSED_MS = "last_elapsed_ms"
        const val KEY_WIDGET_PRIVACY_HIDE_NAMES = "widget_privacy_hide_names"
        const val KEY_WIDGET_SNAPSHOT_DATE = "widget_snapshot_date"
        const val KEY_OTA_AUTO_DOWNLOAD = "ota_auto_download"
        const val KEY_OTA_REPO_SLUG = "ota_repo_slug"
        const val KEY_OTA_LAST_CHECKED_MS = "ota_last_checked_ms"
        const val KEY_OTA_DOWNLOADED_VERSION = "ota_downloaded_version"
        const val KEY_OTA_DOWNLOADED_APK_PATH = "ota_downloaded_apk_path"
        const val DEFAULT_OTA_REPO = "Akashkatageri/TimeBack"

        const val KEY_SOCIAL_LOCK_ENABLED = "social_lock_enabled"
        const val KEY_SOCIAL_PASSWORD_HASH = "social_password_hash"
        const val KEY_SOCIAL_HOURLY_CAP_MIN = "social_hourly_cap_min"
        const val KEY_SOCIAL_LOCKED_PACKAGES = "social_locked_packages"
        const val KEY_SOCIAL_YT_MODE = "social_yt_mode"
        const val KEY_SOCIAL_CHROME_GUARD_ENABLED = "social_chrome_guard_enabled"
        const val KEY_SOCIAL_RESET_REQUEST_MS = "social_reset_request_ms"
        const val KEY_SOCIAL_ACTIVE_LEASE_JSON = "social_active_lease_json"

        @Volatile
        private var INSTANCE: AppPreferences? = null

        fun getInstance(context: Context): AppPreferences {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppPreferences(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
