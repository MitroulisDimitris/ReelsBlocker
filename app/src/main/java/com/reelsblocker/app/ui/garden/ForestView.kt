package com.reelsblocker.app.ui.garden

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import com.reelsblocker.app.garden.Plant

/** [ForestPainter] as a view, swaying gently. Corner radius in px. */
class ForestView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private val painter = ForestPainter(context)
    private var plants: List<Plant> = emptyList()
    private var sprout: ForestPainter.Sprout? = null
    var radius = 28f * resources.displayMetrics.density

    fun set(plants: List<Plant>, sprout: ForestPainter.Sprout?) {
        this.plants = plants
        this.sprout = sprout
        invalidate()
    }

    fun setSprout(sprout: ForestPainter.Sprout?) {
        if (sprout == this.sprout) return
        this.sprout = sprout
        invalidate()
    }

    private val t0 = android.os.SystemClock.uptimeMillis()

    override fun onDraw(canvas: Canvas) {
        // Plants sway slowly, unless Android's "Remove animations" is on. Frames stop by
        // themselves when the block screen is hidden, since only a drawn frame asks for the next.
        val moving = android.animation.ValueAnimator.areAnimatorsEnabled()
        val t = if (moving) (android.os.SystemClock.uptimeMillis() - t0) / 1000.0 else null
        painter.draw(canvas, width.toFloat(), height.toFloat(), radius, plants, sprout, t)
        if (moving) postInvalidateDelayed(50L)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) invalidate()
    }
}
