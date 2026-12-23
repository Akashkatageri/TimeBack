package com.example.timeback.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.timeback.MainActivity
import com.example.timeback.R
import com.example.timeback.domain.RecapEditionSpec

object TimebackNotifications {

    const val CHANNEL_BUDGET = "timeback_budget_alerts"
    const val CHANNEL_RECAPS = "timeback_recap_reminders"
    const val CHANNEL_UPDATES = "timeback_ota_updates"
    const val CHANNEL_LOCK_SESSION = "timeback_lock_sessions"
    const val BUDGET_NOTIFICATION_ID = 9001
    const val OTA_NOTIFICATION_ID = 9002
    const val LOCK_SESSION_NOTIFICATION_ID = 9003
    const val LOCK_WARNING_NOTIFICATION_ID = 9004

    const val EXTRA_NAV_TARGET = "timeback_nav_target"
    const val EXTRA_EDITION_KEY = "timeback_edition_key"
    const val EXTRA_PACKAGE_NAME = "timeback_package_name"

    const val TARGET_TODAY = "today"
    const val TARGET_RECAP = "recap"
    const val TARGET_APP_DETAIL = "app_detail"
    const val TARGET_SETTINGS = "settings"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val budgetChannel = NotificationChannel(
            CHANNEL_BUDGET,
            "Daily budget alerts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Optional daily notification when distraction time reaches your budget."
        }
        val recapChannel = NotificationChannel(
            CHANNEL_RECAPS,
            "Monthly & annual recap reminders",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Optional reminder when a new Timeback recap story is ready."
        }
        val updateChannel = NotificationChannel(
            CHANNEL_UPDATES,
            "App updates (OTA)",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifies when an automatic OTA update APK has finished downloading."
        }
        val lockSessionChannel = NotificationChannel(
            CHANNEL_LOCK_SESSION,
            "Social App Lock timers",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows remaining unlocked social media session countdown."
        }
        manager.createNotificationChannel(budgetChannel)
        manager.createNotificationChannel(recapChannel)
        manager.createNotificationChannel(updateChannel)
        manager.createNotificationChannel(lockSessionChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun sendBudgetLimitAlert(
        context: Context,
        distractionMinutes: Long,
        budgetMinutes: Int,
    ): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAV_TARGET, TARGET_TODAY)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            BUDGET_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val over = (distractionMinutes - budgetMinutes).coerceAtLeast(0L)
        val text = if (over == 0L) {
            "You reached your $budgetMinutes min daily distraction budget."
        } else {
            "Distraction time is $over min over your $budgetMinutes min daily budget."
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_BUDGET)
            .setSmallIcon(R.drawable.ic_timeback_notification)
            .setContentTitle("Daily distraction budget reached")
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(BUDGET_NOTIFICATION_ID, notification)
        return true
    }

    fun sendRecapReminder(
        context: Context,
        spec: RecapEditionSpec,
        summaryLine: String,
    ): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAV_TARGET, TARGET_RECAP)
            putExtra(EXTRA_EDITION_KEY, spec.editionKey)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            spec.notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_RECAPS)
            .setSmallIcon(R.drawable.ic_timeback_notification)
            .setContentTitle("${spec.title} is ready")
            .setContentText(summaryLine)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(spec.notificationId, notification)
        return true
    }

    fun sendOtaUpdateReady(
        context: Context,
        version: String,
    ): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAV_TARGET, TARGET_SETTINGS)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            OTA_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_timeback_notification)
            .setContentTitle("Timeback $version downloaded")
            .setContentText("Tap to install the update.")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(OTA_NOTIFICATION_ID, notification)
        return true
    }

    fun sendSocialLockTimerNotification(
        context: Context,
        appName: String,
        remainingSeconds: Long,
        oneMinuteWarning: Boolean = false,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val mins = remainingSeconds / 60L
        val secs = remainingSeconds % 60L
        val timeText = String.format(java.util.Locale.US, "%d:%02d left", mins, secs)
        val title = if (oneMinuteWarning) {
            "1 minute left in $appName"
        } else {
            "$appName unlocked ($timeText)"
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_LOCK_SESSION)
            .setSmallIcon(R.drawable.ic_timeback_notification)
            .setContentTitle(title)
            .setContentText("Auto-closes when your session timer reaches 0:00.")
            .setOngoing(true)
            .setOnlyAlertOnce(!oneMinuteWarning)
            .build()
        NotificationManagerCompat.from(context).notify(LOCK_SESSION_NOTIFICATION_ID, notification)
    }

    fun cancelSocialLockTimerNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(LOCK_SESSION_NOTIFICATION_ID)
    }

    fun cancelAllNotifications(context: Context) {
        NotificationManagerCompat.from(context).cancelAll()
    }
}
