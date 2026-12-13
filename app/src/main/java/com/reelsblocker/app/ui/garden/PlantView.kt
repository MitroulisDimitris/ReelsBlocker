package com.reelsblocker.app.ui.garden

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import com.reelsblocker.app.garden.PlantShapes
import com.reelsblocker.app.garden.SpeciesCatalog

/** One plant, fitted into the view (3:4) and standing on its bottom edge. */
class PlantView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private val painter = PlantPainter()
    private var shapes: List<PlantShapes.Shape> = emptyList()

    var species = "lavender"; private set
    var growth = 1f; private set
    var state = PlantShapes.State.GROWING; private set
    var soil = true; private set

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        rebuild()
    }

    fun set(
        species: String,
        growth: Float = 1f,
        state: PlantShapes.State = PlantShapes.State.GROWING,
        soil: Boolean = true
    ) {
        if (species == this.species && growth == this.growth && state == this.state && soil == this.soil) return
        this.species = species
        this.growth = growth
        this.state = state
        this.soil = soil
        rebuild()
    }

    private fun rebuild() {
        shapes = PlantShapes.build(species, growth, state, soil)
        val name = SpeciesCatalog[species]?.name ?: species
        contentDescription = when (state) {
            PlantShapes.State.WILTED -> "$name, wilted"
            PlantShapes.State.MENDED -> "$name, mended"
            PlantShapes.State.GROWING -> if (growth >= 1f) name else "$name, ${(growth * 100).toInt()}% grown"
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else {
            w * 4 / 3
        }
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val availW = (width - paddingLeft - paddingRight).toFloat()
        val availH = (height - paddingTop - paddingBottom).toFloat()
        val plantW = minOf(availW, availH * 0.75f)
        painter.draw(canvas, shapes, paddingLeft + availW / 2, (height - paddingBottom).toFloat(), plantW)
    }
}
