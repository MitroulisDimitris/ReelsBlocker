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
 * Keeping up with a scroll: the service re-reads where the videos are every frame while
 * the feed moves (a quick lookup, a few ms). Comparing one reading with the last gives
 * how fast the feed is moving, so each frame draws the covers where the videos are by
 * then, not where they were when read. A video cut off by the top or bottom of the feed
 * keeps that edge pinned there; only edges that are really on screen move.
 */
class FeedVideoCovers(private val service: AccessibilityService) {

    private val main = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager
    private var view: CoverView? = null

    // Main thread only.
    private var velocity = 0f            // px/ms on screen; negative while content moves up
    private var lastRects: List<Rect> = emptyList()
    private var lastReadAt = 0L
    private var scrollingUntil = 0L

    /**
     * A scroll event from the feed ([dy] px since the last one). Until two readings give a
     * real speed, it gives a first guess. Any thread.
     */
    fun onScrolled(dy: Int) {
        main.post {
            val now = SystemClock.uptimeMillis()
            scrollingUntil = now + 300L
            if (now - lastReadAt > 100L) velocity = -dy / 110f
            view?.postInvalidateOnAnimation()
        }
    }

    /**
     * Covers [rects], read at [readAt] (uptimeMillis), clipped to the feed between [top]
     * and [bottom]. Empty hides. Any thread.
     */
    fun show(rects: List<Rect>, readAt: Long, top: Int, bottom: Int) {
        val copy = rects.map { Rect(it) }
        main.post {
            if (copy.isEmpty()) {
                lastRects = emptyList(); lastReadAt = readAt
                removeNow(); return@post
            }
            measureSpeed(copy, readAt, top, bottom)
            val v = view ?: add() ?: return@post
            v.set(copy, readAt, top, bottom)
        }
    }

    /** Speed from how far a video moved since the last reading, by an edge that's on screen. */
    private fun measureSpeed(rects: List<Rect>, readAt: Long, top: Int, bottom: Int) {
        val dt = readAt - lastReadAt
        if (dt in 4L..150L && lastRects.isNotEmpty()) {
            var best: Float? = null
            for (n in rects) for (o in lastRects) {
                val d = when {
                    n.top > top + EDGE && o.top > top + EDGE -> n.top - o.top
                    n.bottom < bottom - EDGE && o.bottom < bottom - EDGE -> n.bottom - o.bottom
                    else -> continue
                }
                if (kotlin.math.abs(d) > 400) continue
                if (best == null || kotlin.math.abs(d) < kotlin.math.abs(best)) best = d.toFloat()
            }
            best?.let { velocity = 0.3f * velocity + 0.7f * (it / dt) }
        } else if (dt > 150L && SystemClock.uptimeMillis() > scrollingUntil) {
            velocity = 0f
        }
        lastRects = rects
        lastReadAt = readAt
    }

    /** Where the feed has moved since [readAt], for drawing now. Main thread. */
    private fun shiftSince(readAt: Long): Float {
        if (velocity == 0f) return 0f
        val now = SystemClock.uptimeMillis()
        if (now > scrollingUntil && now - lastReadAt > 150L) { velocity = 0f; return 0f }
        val dt = (now - readAt + LEAD_MS).coerceIn(0L, MAX_EXTRAPOLATE_MS)
        return velocity * dt
    }

    private fun stillMoving() = velocity != 0f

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
        private var readAt = 0L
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

        fun set(rects: List<Rect>, readAt: Long, top: Int, bottom: Int) {
            this.rects = rects; this.readAt = readAt; this.top = top; this.bottom = bottom
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            // Screen coordinates → this window's coordinates.
            getLocationOnScreen(loc)
            canvas.save()
            canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())
            // How far the feed has moved since these rects were read. Edges cut off by the
            // feed's top or bottom stay put: the video goes on past them.
            val shift = covers.shiftSince(readAt).toInt()
            for (rect in rects) {
                val topCut = rect.top <= top + EDGE
                val bottomCut = rect.bottom >= bottom - EDGE
                val t = maxOf(if (topCut) rect.top else rect.top + shift, top)
                val b = minOf(if (bottomCut) rect.bottom else rect.bottom + shift, bottom)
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
            // Keep drawing every frame while the feed is still moving.
            if (covers.stillMoving()) postInvalidateOnAnimation()
        }
    }

    companion object {
        /** An edge this close to the feed's top or bottom counts as cut off there. */
        private const val EDGE = 3
        /** Draw a little ahead: the frame we draw reaches the screen slightly later. */
        private const val LEAD_MS = 8L
        /** Never extrapolate further than this past a reading. */
        private const val MAX_EXTRAPOLATE_MS = 90L
    }
}
