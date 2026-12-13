package com.reelsblocker.app.ui.garden

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import com.reelsblocker.app.garden.Plant

/** [ForestPainter] as a view. Corner radius in px. */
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

    override fun onDraw(canvas: Canvas) {
        painter.draw(canvas, width.toFloat(), height.toFloat(), radius, plants, sprout)
    }
}
