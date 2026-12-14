package com.reelsblocker.app.ui.garden

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.reelsblocker.app.R
import kotlin.math.min
import kotlin.math.sin

/**
 * A progress bar drawn as a branch: a faint guide line, a stem that grows along it from the
 * left, leaves that unfurl as the stem passes them, and a bud at the growing tip.
 * [progress] runs 0..[MAX], like the ProgressBar it replaces.
 */
class BranchProgressView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var progress: Int = 0
        set(value) {
            val v = value.coerceIn(0, MAX)
            if (v == field) return
            field = v
            contentDescription = "${v * 100 / MAX}% grown"
            invalidate()
        }

    private val d = resources.displayMetrics.density
    private val sage = ContextCompat.getColor(context, R.color.rb_sage)
    private val leafColor = 0xFF7FA46F.toInt()
    private val leafDark = 0xFF5E8A55.toInt()

    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.rb_track)
    }
    private val stemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * d
        strokeCap = Paint.Cap.ROUND
        color = sage
    }
    private val leafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val veinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * d
        strokeCap = Paint.Cap.ROUND
    }

    private val branch = Path()
    private val grown = Path()
    private val leaf = Path()
    private val measure = PathMeasure()
    private val pos = FloatArray(2)
    private val tan = FloatArray(2)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "0% grown"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = resolveSize((22 * d).toInt(), heightMeasureSpec)
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // A gently waving branch across the middle; ends inset so leaves and bud fit.
        branch.reset()
        val pad = 6f * d
        val mid = h / 2f
        val amp = min(2.2f * d, h / 8f)
        val steps = 48
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val x = pad + t * (w - 2 * pad)
            val y = mid + amp * sin(t * 2.6 * Math.PI).toFloat()
            if (i == 0) branch.moveTo(x, y) else branch.lineTo(x, y)
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(branch, guidePaint)
        measure.setPath(branch, false)
        val len = measure.length
        if (len <= 0f) return
        val p = progress / MAX.toFloat()
        val end = len * p
        if (end <= 0f) return

        grown.reset()
        measure.getSegment(0f, end, grown, true)
        canvas.drawPath(grown, stemPaint)

        // Leaves every ~22dp, alternating sides; each unfurls over the next ~16dp of growth.
        val gap = 22f * d
        var at = gap * 0.6f
        var i = 0
        while (at < end) {
            val grow = ((end - at) / (16f * d)).coerceIn(0f, 1f)
            measure.getPosTan(at, pos, tan)
            drawLeaf(canvas, pos[0], pos[1], tan, if (i % 2 == 0) -1f else 1f, grow, i)
            at += gap
            i++
        }

        // The bud at the growing tip (none once it's fully grown: the plant has bloomed).
        if (p < 1f) {
            measure.getPosTan(end, pos, tan)
            leafPaint.color = leafDark
            canvas.drawCircle(pos[0], pos[1], 3.2f * d, leafPaint)
        }
    }

    /** A small almond leaf on [side] (-1 up, 1 down) of the stem, scaled by [grow]. */
    private fun drawLeaf(c: Canvas, x: Float, y: Float, tan: FloatArray, side: Float, grow: Float, i: Int) {
        if (grow <= 0f) return
        val size = (8.5f + (i % 3)) * d * (0.35f + 0.65f * grow)
        val angle = Math.toDegrees(kotlin.math.atan2(tan[1], tan[0]).toDouble()).toFloat()
        c.save()
        c.translate(x, y)
        c.rotate(angle + side * 50f)
        leaf.reset()
        leaf.moveTo(0f, 0f)
        leaf.quadTo(size * 0.5f, -size * 0.42f, size, 0f)
        leaf.quadTo(size * 0.5f, size * 0.42f, 0f, 0f)
        leafPaint.color = if (i % 2 == 0) leafColor else leafDark
        leafPaint.alpha = (255 * (0.4f + 0.6f * grow)).toInt()
        c.drawPath(leaf, leafPaint)
        veinPaint.color = 0x55FFFFFF
        c.drawLine(size * 0.15f, 0f, size * 0.8f, 0f, veinPaint)
        c.restore()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = android.widget.ProgressBar::class.java.name
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, MAX.toFloat(), progress.toFloat()
        )
    }

    companion object { const val MAX = 1000 }
}
