package com.reelsblocker.app.ui.garden

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.content.ContextCompat
import com.reelsblocker.app.R
import com.reelsblocker.app.garden.Plant
import com.reelsblocker.app.garden.PlantShapes
import kotlin.math.max

/**
 * The small forest scene (360 × 200 design) used on the block screen and the widget,
 * cropped like CSS "xMidYMax slice": it fills the box and keeps the ground in view.
 * Shows the user's newest plants, and the sprout that's growing when there is one.
 */
class ForestPainter(context: Context) {

    /** A stretch growing now, drawn large in the middle. */
    data class Sprout(val speciesId: String, val growth: Float)

    private val scene = ContextCompat.getDrawable(context, R.drawable.forest_scene)!!.mutate()
    private val plantPainter = PlantPainter()
    private val clip = Path()

    /** [t] in seconds sways the plants gently; null draws them still (the widget). */
    fun draw(canvas: Canvas, w: Float, h: Float, radius: Float, plants: List<Plant>, sprout: Sprout?, t: Double? = null) {
        canvas.save()
        if (radius > 0f) {
            clip.reset()
            clip.addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW)
            canvas.clipPath(clip)
        }
        val k = max(w / 360f, h / 200f)
        val ox = (w - 360f * k) / 2f
        val oy = h - 200f * k
        scene.setBounds(ox.toInt(), oy.toInt(), (ox + 360f * k).toInt(), (oy + 200f * k).toInt())
        scene.draw(canvas)

        // Newest plants take the nearest spots, so a short strip still shows them.
        // With a sprout, only the far ones, so it stands alone in front.
        val spots = if (sprout == null) NEAR_FIRST.map { GARDEN[it] } else GARDEN.take(3) + GARDEN[3]
        val shown = plants.sortedWith(compareBy<Plant> { it.wild }.thenByDescending { it.plantedAt })
            .take(spots.size)
        for ((i, p) in shown.withIndex().sortedBy { spots[it.index].second }) {
            val (x, y, f) = spots[i]
            val pw = 64f * f * k
            val shapes = PlantShapes.build(
                p.speciesId, 1f,
                if (p.mended) PlantShapes.State.MENDED else PlantShapes.State.GROWING, soil = false
            )
            plantPainter.draw(canvas, shapes, ox + x * k, oy + y * k + pw * 160f / 120f * 9f / 160f, pw, sway(t, i))
        }
        if (sprout != null) {
            val pw = h * 0.75f
            val ph = pw * 160f / 120f
            val shapes = PlantShapes.build(sprout.speciesId, sprout.growth, PlantShapes.State.GROWING, soil = true)
            // Soil line (151 of 160) sits at 94% of the height, as in the design.
            plantPainter.draw(canvas, shapes, w / 2f, h * 0.94f + ph * 9f / 160f, pw, sway(t, 7))
        }
        canvas.restore()
    }

    private fun sway(t: Double?, i: Int): Float =
        if (t == null) 0f else (1.5 * kotlin.math.sin(2 * Math.PI * t / (5.0 + i % 3) + i * 1.3)).toFloat()

    fun bitmap(w: Int, h: Int, radius: Float, plants: List<Plant>, sprout: Sprout?): Bitmap {
        val b = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        draw(Canvas(b), w.toFloat(), h.toFloat(), radius, plants, sprout)
        return b
    }

    companion object {
        /** [x, ground y, size] in the 360 × 200 scene, from the design. */
        private val GARDEN = listOf(
            Triple(110f, 118f, 0.55f), Triple(232f, 116f, 0.55f), Triple(300f, 120f, 0.6f),
            Triple(118f, 172f, 0.8f), Triple(250f, 160f, 0.75f), Triple(292f, 186f, 0.85f), Triple(170f, 192f, 0.9f)
        )
        private val NEAR_FIRST = listOf(3, 4, 5, 6, 0, 1, 2)
    }
}
