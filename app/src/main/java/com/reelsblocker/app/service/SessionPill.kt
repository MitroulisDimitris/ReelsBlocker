package com.reelsblocker.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.reelsblocker.app.R

/**
 * The small countdown shown over Instagram while an unlocked session runs.
 *
 * It lives in the accessibility service because only that service may add a
 * TYPE_ACCESSIBILITY_OVERLAY window. That window type needs no extra permission
 * and stays above Instagram. When the session ends, [onExpired] runs so the
 * service can re-check the screen and block again straight away.
 */
class SessionPill(
    private val service: AccessibilityService,
    private val onExpired: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager

    private var view: View? = null
    private var until = 0L
    private var inInstagram = true

    private val tick = object : Runnable {
        override fun run() {
            val left = until - System.currentTimeMillis()
            if (left <= 0) {
                removeNow()
                onExpired()
                return
            }
            view?.findViewById<TextView>(R.id.tv_timer)?.text = format(left)
            main.postDelayed(this, 1000L - (left % 1000L).coerceAtMost(999L))
        }
    }

    /** Starts (or restarts) the countdown to [untilMs]. Safe to call from any thread. */
    fun start(untilMs: Long) {
        main.post {
            until = untilMs
            main.removeCallbacks(tick)
            if (until > System.currentTimeMillis()) {
                ensureView()
                applyVisibility()
                tick.run()
            }
        }
    }

    fun stop() {
        main.post { removeNow() }
    }

    /** The pill only shows while Instagram is in front. */
    fun setInInstagram(value: Boolean) {
        main.post {
            inInstagram = value
            applyVisibility()
        }
    }

    private fun removeNow() {
        main.removeCallbacks(tick)
        until = 0L
        view?.let {
            try { wm.removeView(it) } catch (_: Exception) { }
        }
        view = null
    }

    private fun applyVisibility() {
        view?.visibility = if (inInstagram) View.VISIBLE else View.GONE
    }

    private fun ensureView() {
        if (view != null) return
        val v = LayoutInflater.from(service).inflate(R.layout.timer_pill, null)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Below Instagram's top bar, over the video, so no buttons are covered.
            y = (service.resources.displayMetrics.density * 92).toInt()
        }
        try {
            wm.addView(v, lp)
            view = v
        } catch (_: Exception) { }
    }

    private fun format(ms: Long): String {
        val secs = ((ms + 999) / 1000).toInt()
        return "%d:%02d left".format(secs / 60, secs % 60)
    }
}
