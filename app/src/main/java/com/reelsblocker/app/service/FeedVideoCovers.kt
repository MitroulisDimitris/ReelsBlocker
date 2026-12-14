package com.reelsblocker.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.reelsblocker.app.R

/**
 * Covers the videos in Instagram's home feed while Reels are closed. Instagram's feed has
 * no pause control to press (a tap only toggles the sound), so each video gets a calm card
 * over it instead. The window ignores touches: scrolling and everything else go straight
 * through to Instagram. Rects are in screen coordinates. Safe to call from any thread.
 */
class FeedVideoCovers(private val service: AccessibilityService) {

    private val main = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager
    private var view: CoverView? = null

    /** Covers [rects], clipped to the feed between [top] and [bottom]. Empty hides. */
    fun show(rects: List<Rect>, top: Int, bottom: Int) {
        val copy = rects.map { Rect(it) }
        main.post {
            if (copy.isEmpty()) { removeNow(); return@post }
            val v = view ?: add() ?: return@post
            v.set(copy, top, bottom)
        }
    }

    fun hide() = main.post { removeNow() }

    val isShowing: Boolean get() = view != null

    private fun add(): CoverView? {
        val v = CoverView(service)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        return try {
            wm.addView(v, lp)
            view = v
            v
        } catch (_: Exception) { null }
    }

    private fun removeNow() {
        view?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        view = null
    }

    private class CoverView(context: Context) : View(context) {
        private val d = resources.displayMetrics.density
        private var rects: List<Rect> = emptyList()
        private var top = 0
        private var bottom = 0
        private val loc = IntArray(2)
        private val r = RectF()

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1F1B18.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * d
            color = ContextCompat.getColor(context, R.color.rb_sage)
        }
        private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.rb_sage_soft)
        }
        private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.rb_on_sage)
            textSize = 17f * d
            textAlign = Paint.Align.CENTER
            typeface = ResourcesCompat.getFont(context, R.font.rb_sans)
        }
        private val sub = Paint(title).apply {
            textSize = 13f * d
            color = 0xB3FFF9F2.toInt()
        }

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        fun set(rects: List<Rect>, top: Int, bottom: Int) {
            this.rects = rects; this.top = top; this.bottom = bottom
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            // Screen coordinates → this window's coordinates.
            getLocationOnScreen(loc)
            canvas.save()
            canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())
            for (rect in rects) {
                val t = maxOf(rect.top, top)
                val b = minOf(rect.bottom, bottom)
                if (b <= t) continue
                canvas.drawRect(rect.left.toFloat(), t.toFloat(), rect.right.toFloat(), b.toFloat(), fill)
                // The label sits in the middle of the visible part, if there's room for it.
                if (b - t < 110 * d) continue
                val cx = rect.exactCenterX()
                val cy = (t + b) / 2f
                val rad = 24f * d
                canvas.drawCircle(cx, cy - 26 * d, rad, ring)
                r.set(cx - 8 * d, cy - 36 * d, cx - 3 * d, cy - 16 * d)
                canvas.drawRoundRect(r, 2 * d, 2 * d, bar)
                r.offset(11 * d, 0f)
                canvas.drawRoundRect(r, 2 * d, 2 * d, bar)
                canvas.drawText("Video paused", cx, cy + 22 * d, title)
                canvas.drawText("Reels are closed for now", cx, cy + 42 * d, sub)
            }
            canvas.restore()
        }
    }
}
