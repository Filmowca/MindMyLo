package com.craft.capturespace.data

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Local offline periodic WorkManager task checking whether 90 days (one quarter) have passed
 * since the last `.zip` backup export (or first launch if no backup was made yet).
 */
class BackupReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : Worker(appContext, params) {

    override fun doWork(): Result {
        val s = Settings(applicationContext)
        if (!s.quarterlyBackupReminder) return Result.success()

        val now = System.currentTimeMillis()
        val baseline = s.backupBaselineTimestamp()
        if (now - baseline >= NINETY_DAYS_MS && now - s.lastBackupReminderNotifiedMs >= NINETY_DAYS_MS) {
            Notifications.createChannels(applicationContext)
            Notifications.backupReminder(applicationContext)
            s.lastBackupReminderNotifiedMs = now
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "mindmylo_quarterly_backup_reminder"
        const val NINETY_DAYS_MS = 90L * 24L * 3600_000L

        fun sync(ctx: Context) {
            val appCtx = ctx.applicationContext
            val s = Settings(appCtx)
            s.ensureFirstLaunchTimestamp()
            val wm = runCatching { WorkManager.getInstance(appCtx) }.getOrNull() ?: return
            if (s.quarterlyBackupReminder) {
                val request = PeriodicWorkRequestBuilder<BackupReminderWorker>(1, TimeUnit.DAYS).build()
                wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            } else {
                wm.cancelUniqueWork(WORK_NAME)
            }
        }
    }
}
