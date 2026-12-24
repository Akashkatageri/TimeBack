package com.example.timeback.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.timeback.data.TimebackRepository
import com.example.timeback.lock.AppLockMonitorService
import java.util.concurrent.TimeUnit

class UsageSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = TimebackRepository.getInstance(applicationContext)
        AppLockMonitorService.ensureRunningIfPermitted(applicationContext)
        return try {
            repo.syncNow(manual = false)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

object WorkScheduler {
    private const val PERIODIC_SYNC_WORK = "timeback_periodic_usage_sync"
    private const val IMMEDIATE_SYNC_WORK = "timeback_immediate_usage_sync"
    private const val LEGACY_PERIODIC_OTA_WORK = "timeback_periodic_ota_check"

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

    fun cancelAllWork(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(PERIODIC_SYNC_WORK)
        wm.cancelUniqueWork(IMMEDIATE_SYNC_WORK)
        wm.cancelUniqueWork(LEGACY_PERIODIC_OTA_WORK)
        wm.cancelAllWork()
    }
}
