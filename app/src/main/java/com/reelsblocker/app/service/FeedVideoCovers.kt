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
import android.os.SystemClock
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
 * through to Instagram. Rects are in screen coordinates.
 *
 * Keeping up with a fast scroll: reading the screen takes ~200 ms, far too slow to follow a
 * fling. So the covers move with the feed's own scroll events ([onScrolled], which arrive
 * about every 110 ms carrying how far the feed moved), glide on at the current speed in
 * between, and every screen reading is shifted by how far the feed scrolled while it was
 * being taken ([scrollOffset] when the reading started).
 */
class FeedVideoCovers(private val service: AccessibilityService) {

    private val main = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager
    private var view: CoverView? = null

    // Scroll tracking. Written on the main thread, read from the worker too.
    @Volatile private var scrolled = 0f          // total dy reported so far
    @Volatile private var velocity = 0f          // px per ms, from the last two reports
    @Volatile private var lastReportAt = 0L      // uptimeMillis

    /**
     * How far the feed has scrolled by now: what's been reported plus a guess for the
     * motion since (the reports trail the real scroll). Any thread.
     */
    fun scrollOffset(): Float {
        val since = (SystemClock.uptimeMillis() - lastReportAt).coerceIn(0L, MAX_GLIDE_MS)
        return scrolled + velocity * since
    }

    /** A scroll event from the feed: it moved [dy] px since the last one. Main thread. */
    fun onScrolled(dy: Int) {
        val now = SystemClock.uptimeMillis()
        val gap = now - lastReportAt
        // Continue from where the glide had got to, so the covers never jump backwards.
        val shown = scrollOffset()
        scrolled += dy
        velocity = if (gap in 1..300) dy / gap.toFloat() else dy / 110f
        // A report means motion up to now is accounted for; whatever the glide overshot
        // is absorbed by starting the next glide from the larger of the two.
        if ((dy > 0 && shown > scrolled) || (dy < 0 && shown < scrolled)) scrolled = shown
        lastReportAt = now
        view?.postInvalidateOnAnimation()
    }

    /**
     * Covers [rects] (read when the feed had scrolled [atOffset]), clipped to the feed
     * between [top] and [bottom]. Empty hides. Any thread.
     */
    fun show(rects: List<Rect>, atOffset: Float, top: Int, bottom: Int) {
        val copy = rects.map { Rect(it) }
        main.post {
            if (copy.isEmpty()) { removeNow(); return@post }
            val v = view ?: add() ?: return@post
            v.set(copy, atOffset, top, bottom)
        }
    }

    fun hide() = main.post { removeNow() }

    val isShowing: Boolean get() = view != null

    private fun add(): CoverView? {
        val v = CoverView(service, this)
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

    private class CoverView(context: Context, private val covers: FeedVideoCovers) : View(context) {
        private val d = resources.displayMetrics.density
        private var rects: List<Rect> = emptyList()
        private var atOffset = 0f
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

        fun set(rects: List<Rect>, atOffset: Float, top: Int, bottom: Int) {
            this.rects = rects; this.atOffset = atOffset; this.top = top; this.bottom = bottom
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            // Screen coordinates → this window's coordinates.
            getLocationOnScreen(loc)
            canvas.save()
            canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())
            // How far the feed has moved since these rects were read.
            val shift = (covers.scrollOffset() - atOffset).toInt()
            for (rect in rects) {
                val t = maxOf(rect.top - shift, top)
                val b = minOf(rect.bottom - shift, bottom)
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
            // Keep gliding while the feed is still moving.
            if (SystemClock.uptimeMillis() - covers.lastReportAt < MAX_GLIDE_MS) postInvalidateOnAnimation()
        }
    }

    companion object {
        /** Glide no further than one report interval past the last report. */
        private const val MAX_GLIDE_MS = 130L
    }
}
