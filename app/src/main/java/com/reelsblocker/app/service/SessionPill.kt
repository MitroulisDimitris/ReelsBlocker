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
 * The small countdown shown over Instagram while unlocked minutes ("4:58 left") or the
 * daily allowance ("12:40 left today") are being spent, i.e. while a reel is on screen.
 *
 * It lives in the accessibility service because only that service may add a
 * TYPE_ACCESSIBILITY_OVERLAY window. That window type needs no extra permission
 * and stays above Instagram. The service does the counting and calls [show].
 */
class SessionPill(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager

    private var view: View? = null
    private var inInstagram = true
    private var shown = false
    // Reels drop off screen for a moment while swiping; don't flicker the pill.
    private val hideLater = Runnable { removeNow() }

    /**
     * Shows [leftMs] ("4:58 left" + [suffix]); null hides it after a short grace.
     * Safe from any thread.
     */
    fun show(leftMs: Long?, suffix: String = "") {
        main.post {
            if (leftMs == null) {
                if (shown) {
                    main.removeCallbacks(hideLater)
                    main.postDelayed(hideLater, 1200L)
                }
                return@post
            }
            main.removeCallbacks(hideLater)
            ensureView()
            applyVisibility()
            shown = true
            view?.findViewById<TextView>(R.id.tv_timer)?.text = format(leftMs) + suffix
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
        main.removeCallbacks(hideLater)
        shown = false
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
