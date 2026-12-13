package com.reelsblocker.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.reelsblocker.app.R
import com.reelsblocker.app.garden.Garden
import com.reelsblocker.app.garden.GardenEngine
import com.reelsblocker.app.ui.MainActivity
import com.reelsblocker.app.ui.garden.ForestPainter
import com.reelsblocker.app.ui.garden.GardenText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Home-screen widget: the sprout and its countdown during a stretch, the garden
 * and "Plant a seed" between stretches. Redrawn by GardenSync on every change,
 * and every 30 minutes by the system.
 */
class GardenWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refreshAsync(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        refreshAsync(context)
    }

    private fun refreshAsync(context: Context) {
        val pending = goAsync()
        val app = context.applicationContext
        scope.launch {
            try {
                updateAll(app, Garden.engine(app).snapshot())
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Blocking (draws bitmaps); call off the main thread. */
        fun updateAll(context: Context, snap: GardenEngine.Snapshot) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, GardenWidget::class.java))
            if (ids.isEmpty()) return
            val painter = ForestPainter(context)
            for (id in ids) {
                manager.updateAppWidget(id, build(context, manager, id, snap, painter))
            }
        }

        private fun build(
            context: Context, manager: AppWidgetManager, id: Int,
            snap: GardenEngine.Snapshot, painter: ForestPainter
        ): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_garden)
            val d = context.resources.displayMetrics.density
            val now = System.currentTimeMillis()
            val s = snap.growing?.stretch

            // The image fills what's left after the padding and the two text rows.
            val opts = manager.getAppWidgetOptions(id)
            // In portrait the widget is min-width wide and max-height tall.
            val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250).takeIf { it > 0 } ?: 250
            val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110).takeIf { it > 0 } ?: 110
            val imgW = ((wDp - 24) * d).toInt().coerceIn(80, 1000)
            val imgH = ((hDp - 24 - 64) * d).toInt().coerceIn(40, 700)
            val sprout = s?.let { ForestPainter.Sprout(it.speciesId, it.progressAt(now)) }
            v.setImageViewBitmap(R.id.w_forest, painter.bitmap(imgW, imgH, 16f * d, snap.plants, sprout))

            val open = PendingIntent.getActivity(
                context, 10, Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.w_root, open)

            if (s != null) {
                v.setTextViewText(R.id.w_title, "${GardenText.title(s.speciesId)} · ${GardenText.duration(s.durationMin)}")
                v.setTextViewText(R.id.w_count, "${(s.progressAt(now) * 100).toInt()}%")
                v.setTextViewText(R.id.w_detail, "Blooms ${GardenText.hhmm(s.endsAt)}")
                v.setViewVisibility(R.id.w_plant, View.GONE)
                v.setViewVisibility(R.id.w_left, View.VISIBLE)
                // Counts down by itself; no redraw needed each minute.
                v.setChronometer(R.id.w_left, SystemClock.elapsedRealtime() + (s.endsAt - now), null, true)
                v.setChronometerCountDown(R.id.w_left, true)
                v.setContentDescription(R.id.w_forest,
                    "Your ${GardenText.name(s.speciesId)} is growing, blooms at ${GardenText.hhmm(s.endsAt)}")
            } else {
                val count = snap.plants.size
                v.setTextViewText(R.id.w_title, "${snap.season.kind.label} garden")
                v.setTextViewText(R.id.w_count, "$count plant${if (count == 1) "" else "s"}")
                val waiting = snap.waiting.firstOrNull()
                v.setTextViewText(R.id.w_detail,
                    if (waiting != null) "Your ${GardenText.name(waiting.speciesId)} bloomed" else "")
                v.setViewVisibility(R.id.w_left, View.GONE)
                v.setViewVisibility(R.id.w_plant, View.VISIBLE)
                v.setTextViewText(R.id.w_plant, if (waiting != null) "Plant it" else "Plant a seed")
                v.setChronometer(R.id.w_left, 0, null, false)
                val plant = PendingIntent.getActivity(
                    context, 11, Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        .putExtra(MainActivity.EXTRA_OPEN_PICKER, true),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                v.setOnClickPendingIntent(R.id.w_plant, plant)
                v.setContentDescription(R.id.w_forest, "Your garden, $count plants")
            }
            return v
        }
    }
}
