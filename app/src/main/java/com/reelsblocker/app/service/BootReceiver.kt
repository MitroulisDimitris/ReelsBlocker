package com.reelsblocker.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.*
import com.reelsblocker.app.data.AppPreferences
import com.reelsblocker.app.data.PendingChange
import java.util.concurrent.TimeUnit

/** Restarts the overlay service after a device reboot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            // The phone may have gone off while Instagram was grey.
            Grayscale.restore(context)
            context.startService(Intent(context, OverlayService::class.java))
            // Redraw the widget and re-arm the bloom notification.
            com.reelsblocker.app.garden.GardenSync.changed(context)
        }
    }
}

/**
 * WorkManager task that runs 24 hours after a settings change is staged.
 * Promotes pending values to live values atomically.
 */
class PendingChangesWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPreferences(context)
        val now = System.currentTimeMillis()

        // Apply pending block mode
        prefs.pendingBlockMode?.let { pending ->
            if (now >= pending.appliesAt) {
                prefs.blockMode = pending.value
                prefs.pendingBlockMode = null
            }
        }

        // Apply pending schedule
        prefs.pendingScheduleChange?.let { pending ->
            if (now >= pending.scheduledAt + PendingChange.DELAY_MS) {
                prefs.scheduleMode = pending.mode
                prefs.sessionDurationMinutes = pending.sessionDuration
                prefs.windowStart = java.time.LocalTime.of(pending.windowStartH, pending.windowStartM)
                prefs.windowEnd = java.time.LocalTime.of(pending.windowEndH, pending.windowEndM)
                prefs.pendingScheduleChange = null
            }
        }

        return Result.success()
    }

    companion object {
        private const val WORK_TAG = "pending_changes"

        /**
         * Schedule a one-time work request 24h from now.
         * Safe to call multiple times — WorkManager deduplicates by tag.
         */
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<PendingChangesWorker>()
                .setInitialDelay(24, TimeUnit.HOURS)
                .addTag(WORK_TAG)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_TAG, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelAllWorkByTag(WORK_TAG)
        }
    }
}
