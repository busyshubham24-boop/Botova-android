package com.botova.browser

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Calendar-based update cadence. This deliberately uses the device's current zone rather
 * than a 24-hour duration, so DST and timezone changes do not shift the intended local midnight.
 */
object UpdateSchedulePolicy {
    fun localDayKey(nowMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().toString()

    fun nextLocalMidnightEpochMs(nowMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): Long {
        val now = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        return now.toLocalDate().plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    fun delayUntilNextLocalMidnightMs(nowMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): Long =
        (nextLocalMidnightEpochMs(nowMs, zoneId) - nowMs).coerceAtLeast(1L)

    /**
     * A missed run is one catch-up, regardless of how many calendar days were missed.
     * The persisted day key prevents duplicate catch-up checks on the same local day.
     */
    fun isCheckDue(lastCheckedDay: String?, nowMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): Boolean =
        lastCheckedDay.isNullOrBlank() || lastCheckedDay != localDayKey(nowMs, zoneId)
}

/** Process-wide lock shared by foreground and WorkManager checks. */
object UpdateDailyCheckGate {
    @Synchronized
    fun claim(prefs: PrefsManager, dayKey: String, nowMs: Long): Boolean =
        prefs.beginDailyUpdateCheck(dayKey, nowMs)
}

object UpdateScheduler {
    private const val MIDNIGHT_TAG = "botova-update-midnight"
    private const val CATCH_UP_PREFIX = "botova-update-catch-up-"

    fun ensureScheduled(context: Context) {
        val appContext = context.applicationContext
        val prefs = PrefsManager(appContext)
        if (!prefs.autoCheckUpdates) {
            WorkManager.getInstance(appContext).cancelAllWorkByTag(MIDNIGHT_TAG)
            return
        }
        scheduleCatchUp(appContext)
        scheduleNextLocalMidnight(appContext)
    }

    fun scheduleCatchUp(context: Context) {
        val appContext = context.applicationContext
        val prefs = PrefsManager(appContext)
        if (!prefs.autoCheckUpdates) return
        val now = System.currentTimeMillis()
        if (!UpdateSchedulePolicy.isCheckDue(prefs.lastUpdateCheckLocalDay, now)) return
        val day = UpdateSchedulePolicy.localDayKey(now)
        val request = OneTimeWorkRequestBuilder<GitHubUpdateCheckWorker>()
            .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES)
            .setConstraints(networkConstraints())
            .setInputData(workDataOf(GitHubUpdateCheckWorker.KEY_KIND to GitHubUpdateCheckWorker.KIND_CATCH_UP))
            .addTag("botova-update-catch-up")
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            "$CATCH_UP_PREFIX$day",
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun scheduleNextLocalMidnight(context: Context) {
        val appContext = context.applicationContext
        if (!PrefsManager(appContext).autoCheckUpdates) return
        val now = System.currentTimeMillis()
        val targetEpoch = UpdateSchedulePolicy.nextLocalMidnightEpochMs(now)
        val delay = (targetEpoch - now).coerceAtLeast(1L)
        val request = OneTimeWorkRequestBuilder<GitHubUpdateCheckWorker>()
            .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(networkConstraints())
            .setInputData(workDataOf(GitHubUpdateCheckWorker.KEY_KIND to GitHubUpdateCheckWorker.KIND_MIDNIGHT))
            .addTag(MIDNIGHT_TAG)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            "botova-update-midnight-$targetEpoch",
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun rescheduleAfterClockChange(context: Context, completion: () -> Unit = {}) {
        val appContext = context.applicationContext
        val operation = WorkManager.getInstance(appContext).cancelAllWorkByTag(MIDNIGHT_TAG)
        Thread {
            try {
                operation.result.get(10, TimeUnit.SECONDS)
            } catch (_: Exception) {
                // Daily persisted gating makes stale work harmless even if cancellation is delayed.
            } finally {
                ensureScheduled(appContext)
                completion()
            }
        }.start()
    }

    private fun networkConstraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()
}

class GitHubUpdateCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        return try {
            val prefs = PrefsManager(applicationContext)
            if (!prefs.autoCheckUpdates) return Result.success()
            val inProgress = GitHubUpdateManager.runScheduledCheck(applicationContext)
            if (inProgress) {
                // Another process was in the middle of today's check. Retry after the
                // persisted 15-minute recovery window instead of burning this daily slot.
                Result.retry()
            } else {
                Result.success()
            }
        } catch (_: Exception) {
            // The manager fails closed. Do not spin on network/security failures.
            Result.success()
        } finally {
            UpdateScheduler.scheduleNextLocalMidnight(applicationContext)
        }
    }

    companion object {
        const val KEY_KIND = "kind"
        const val KIND_CATCH_UP = "catch_up"
        const val KIND_MIDNIGHT = "midnight"
    }
}

class UpdateTimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED -> {
                val pendingResult = goAsync()
                UpdateScheduler.rescheduleAfterClockChange(context) { pendingResult.finish() }
            }
        }
    }
}
