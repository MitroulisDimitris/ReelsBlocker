package com.reelsblocker.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.CountDownTimer
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.reelsblocker.app.R

/**
 * Runs during a granted Reels session.
 * Shows a floating pill (drawn over Instagram) with the remaining time.
 * When the countdown reaches zero it fires ACTION_SESSION_EXPIRED to OverlayService.
 */
class TimerService : Service() {

    private lateinit var wm: WindowManager
    private var pillView: android.view.View? = null
    private var countDownTimer: CountDownTimer? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startForeground(NOTIFICATION_ID, buildNotification("Starting…"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val until = intent?.getLongExtra(EXTRA_UNTIL, 0L) ?: 0L
        val remaining = until - System.currentTimeMillis()
        if (remaining <= 0) {
            onSessionExpired()
            return START_NOT_STICKY
        }
        showPill()
        startCountdown(remaining)
        return START_NOT_STICKY
    }

    private fun showPill() {
        if (pillView != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.timer_pill, null)
        pillView = view

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 16; y = 80
        }
        wm.addView(view, params)
    }

    private fun updatePill(remainingMs: Long) {
        val secs = (remainingMs / 1000).toInt()
        val label = "%d:%02d".format(secs / 60, secs % 60)
        pillView?.findViewById<TextView>(R.id.tv_timer)?.text = label
        updateNotification(label)
    }

    private fun startCountdown(durationMs: Long) {
        countDownTimer?.cancel()
        countDownTimer = object : CountDownTimer(durationMs, 1000L) {
            override fun onTick(remaining: Long) = updatePill(remaining)
            override fun onFinish() = onSessionExpired()
        }.start()
    }

    private fun onSessionExpired() {
        removePill()
        startService(Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_SESSION_EXPIRED
        })
        stopSelf()
    }

    private fun removePill() {
        pillView?.let {
            try { wm.removeView(it) } catch (_: Exception) { }
            pillView = null
        }
    }

    private fun buildNotification(label: String): Notification {
        val channelId = "rb_timer"
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(channelId) == null) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Reels timer", NotificationManager.IMPORTANCE_LOW)
            )
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Reels session: $label remaining")
            .setSmallIcon(R.drawable.ic_timer)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(label: String) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(label))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        countDownTimer?.cancel()
        removePill()
    }

    companion object {
        const val EXTRA_UNTIL = "until_ms"
        private const val NOTIFICATION_ID = 1002

        fun start(context: Context, untilMs: Long) {
            context.startService(Intent(context, TimerService::class.java).apply {
                putExtra(EXTRA_UNTIL, untilMs)
            })
        }
    }
}
