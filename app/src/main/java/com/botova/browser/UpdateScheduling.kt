package com.botova.browser

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** WorkManager runs this battery-friendly cadence approximately every 48 hours. */
object UpdateSchedulePolicy {
    const val CHECK_INTERVAL_HOURS = 48L
    const val CHECK_INTERVAL_MS = CHECK_INTERVAL_HOURS * 60L * 60L * 1000L

    fun isCheckDue(lastCheckedAtMs: Long, nowMs: Long): Boolean =
        lastCheckedAtMs <= 0L || nowMs < lastCheckedAtMs ||
            nowMs - lastCheckedAtMs >= CHECK_INTERVAL_MS
}

/** Shared persisted gate prevents the foreground and background checks from racing. */
object UpdateCheckGate {
    @Synchronized
    fun claim(prefs: PrefsManager, nowMs: Long): Boolean =
        prefs.beginUpdateCheck(nowMs)
}

object UpdateScheduler {
    private const val WORK_NAME = "botova-github-update-check-48h"

    fun ensureScheduled(context: Context) {
        val appContext = context.applicationContext
        val manager = WorkManager.getInstance(appContext)

        // Remove one-time daily jobs left by previous app versions. They share the same
        // worker class, so keeping them would create redundant wakeups after the migration.
        manager.cancelAllWorkByTag("botova-update-midnight")
        manager.cancelAllWorkByTag("botova-update-catch-up")

        if (!PrefsManager(appContext).autoCheckUpdates) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }

        val request = PeriodicWorkRequestBuilder<GitHubUpdateCheckWorker>(
            UpdateSchedulePolicy.CHECK_INTERVAL_HOURS,
            TimeUnit.HOURS
        )
            .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()

        manager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}

class GitHubUpdateCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        return try {
            val prefs = PrefsManager(applicationContext)
            if (!prefs.autoCheckUpdates) return Result.success()
            if (GitHubUpdateManager.runScheduledCheck(applicationContext)) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (_: Exception) {
            // Do not spin on transient network or policy failures; the 48-hour schedule retries.
            Result.success()
        }
    }
}
