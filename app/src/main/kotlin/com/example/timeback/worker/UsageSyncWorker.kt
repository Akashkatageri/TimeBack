package com.example.timeback.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.timeback.data.AppPreferences
import com.example.timeback.data.TimebackRepository
import com.example.timeback.update.OtaUpdateManager
import java.util.concurrent.TimeUnit

class UsageSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = TimebackRepository.getInstance(applicationContext)
        return try {
            repo.syncNow(manual = false)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class OtaCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPreferences.getInstance(applicationContext)
        if (!prefs.current().otaAutoDownloadEnabled) return Result.success()
        val updater = OtaUpdateManager.getInstance(applicationContext)
        return try {
            updater.checkForUpdates(
                autoDownloadIfAvailable = true,
                notifyIfDownloaded = true,
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

object WorkScheduler {
    private const val PERIODIC_SYNC_WORK = "timeback_periodic_usage_sync"
    private const val IMMEDIATE_SYNC_WORK = "timeback_immediate_usage_sync"
    private const val PERIODIC_OTA_WORK = "timeback_periodic_ota_check"

    fun schedulePeriodicSync(context: Context) {
        val request = PeriodicWorkRequestBuilder<UsageSyncWorker>(
            15L,
            TimeUnit.MINUTES,
        ).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_SYNC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun enqueueImmediateSync(context: Context) {
        val request = OneTimeWorkRequestBuilder<UsageSyncWorker>().build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            IMMEDIATE_SYNC_WORK,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun schedulePeriodicOtaCheck(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<OtaCheckWorker>(
            12L,
            TimeUnit.HOURS,
        ).setConstraints(constraints).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_OTA_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelPeriodicOtaCheck(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(PERIODIC_OTA_WORK)
    }

    fun cancelAllWork(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(PERIODIC_SYNC_WORK)
        wm.cancelUniqueWork(IMMEDIATE_SYNC_WORK)
        wm.cancelUniqueWork(PERIODIC_OTA_WORK)
        wm.cancelAllWork()
    }
}
