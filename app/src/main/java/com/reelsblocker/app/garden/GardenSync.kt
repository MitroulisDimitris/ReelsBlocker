package com.reelsblocker.app.garden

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
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.reelsblocker.app.R
import com.reelsblocker.app.ui.MainActivity
import com.reelsblocker.app.widget.GardenWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Keeps everything outside the app in step with the garden. Call [changed] after any
 * change (a stretch started, planted, wilted or given up): it re-arms the bloom
 * notification for the stretch now growing, or cancels it, and redraws the widgets.
 */
object GardenSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val BLOOM_WORK = "garden_bloom"
    const val CHANNEL_ID = "rb_garden"
    private const val NOTIFICATION_ID = 2001

    fun changed(context: Context) {
        val app = context.applicationContext
        scope.launch { syncNow(app) }
    }

    /** Blocking; call off the main thread. */
    fun syncNow(context: Context) {
        val snap = Garden.engine(context).snapshot()
        val growing = snap.growing?.stretch
        val wm = WorkManager.getInstance(context)
        if (growing == null) {
            wm.cancelUniqueWork(BLOOM_WORK)
        } else {
            val delay = (growing.endsAt - System.currentTimeMillis()).coerceAtLeast(0)
            wm.enqueueUniqueWork(
                BLOOM_WORK, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<BloomWorker>()
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                    .setInputData(workDataOf(BloomWorker.KEY_STRETCH to growing.id))
                    .build()
            )
        }
        GardenWidget.updateAll(context, snap)
    }

    /** "Your lavender bloomed." Quiet: planting it has no deadline. */
    fun notifyBloom(context: Context, bloomed: Stretch, revived: List<Stretch>) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Garden", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "When something you grew is ready to plant"
                }
            )
        }
        val name = (SpeciesCatalog[bloomed.speciesId]?.name ?: bloomed.speciesId).lowercase()
        val title = "Your $name bloomed"
        val text = revived.firstOrNull()?.let {
            val r = (SpeciesCatalog[it.speciesId]?.name ?: it.speciesId).lowercase()
            "And your $r recovered. Plant them when you like."
        } ?: "You kept it safe. Plant it when you like."
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sprout)
            .setColor(ContextCompat.getColor(context, R.color.rb_sage))
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
        } catch (_: SecurityException) { }
    }

    fun clearBloomNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}

/** Runs at a stretch's end time: settles it and, if it bloomed, says so. */
class BloomWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_STRETCH, -1)
        val engine = Garden.engine(applicationContext)
        engine.reconcile()
        val snap = engine.snapshot()
        // Notify only if this stretch really bloomed (not wilted by an unlock meanwhile).
        val bloomed = snap.waiting.firstOrNull { it.id == id && !it.mended }
        if (bloomed != null) {
            GardenSync.notifyBloom(applicationContext, bloomed, snap.waiting.filter { it.revivedBy == id })
        }
        GardenSync.syncNow(applicationContext)
        return Result.success()
    }

    companion object {
        const val KEY_STRETCH = "stretch"
    }
}
