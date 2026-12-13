package com.reelsblocker.app.ui.garden

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.reelsblocker.app.garden.PathData
import com.reelsblocker.app.garden.PlantShapes
import com.reelsblocker.app.garden.PlantShapes.Shape

/** Draws [PlantShapes] onto a Canvas. One instance per view; not thread-safe. */
class PlantPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val curve = Path()

    /**
     * Draws a plant whose 120 × 160 box is [width] wide, with the bottom of the box at
     * ([centerX], [bottomY]). [swayDeg] leans it from where it meets the soil.
     */
    fun draw(canvas: Canvas, shapes: List<Shape>, centerX: Float, bottomY: Float, width: Float, swayDeg: Float = 0f) {
        val k = width / 120f
        canvas.save()
        // The soil line is at 151 of 160.
        if (swayDeg != 0f) canvas.rotate(swayDeg, centerX, bottomY - 9f * k)
        canvas.translate(centerX - 60f * k, bottomY - 160f * k)
        canvas.scale(k, k)
        for (s in shapes) drawShape(canvas, s)
        canvas.restore()
    }

    private fun drawShape(canvas: Canvas, s: Shape) {
        when (s) {
            is Shape.Oval -> {
                canvas.save()
                if (s.rot != 0f) canvas.rotate(s.rot, s.cx, s.cy)
                fill.color = s.fill
                fill.alpha = (s.alpha * 255).toInt()
                canvas.drawOval(s.cx - s.rx, s.cy - s.ry, s.cx + s.rx, s.cy + s.ry, fill)
                if (s.stroke != 0 && s.strokeW > 0f) {
                    stroke.color = s.stroke
                    stroke.strokeWidth = s.strokeW
                    canvas.drawOval(s.cx - s.rx, s.cy - s.ry, s.cx + s.rx, s.cy + s.ry, stroke)
                }
                canvas.restore()
            }
            is Shape.Line -> {
                stroke.color = s.color
                stroke.strokeWidth = s.w
                canvas.drawLine(s.x1, s.y1, s.x2, s.y2, stroke)
            }
            is Shape.Curve -> {
                curve.reset()
                curve.moveTo(s.x0, s.y0)
                curve.quadTo(s.cx, s.cy, s.x1, s.y1)
                stroke.color = s.color
                stroke.strokeWidth = s.w
                canvas.drawPath(curve, stroke)
            }
            is Shape.PathShape -> {
                val p = path(s.d)
                canvas.save()
                canvas.translate(s.tx, s.ty)
                canvas.scale(s.scale, s.scale)
                if (s.fill != 0) {
                    fill.color = s.fill
                    canvas.drawPath(p, fill)
                }
                if (s.stroke != 0 && s.strokeW > 0f) {
                    stroke.color = s.stroke
                    // Scales with the path, as in the SVG design.
                    stroke.strokeWidth = s.strokeW
                    canvas.drawPath(p, stroke)
                }
                canvas.restore()
            }
        }
    }

    companion object {
        private val cache = HashMap<String, Path>()
        private fun path(d: String): Path = cache.getOrPut(d) {
            Path().apply {
                for (c in PathData.parse(d)) when (c) {
                    is PathData.Cmd.Move -> moveTo(c.x, c.y)
                    is PathData.Cmd.Line -> lineTo(c.x, c.y)
                    is PathData.Cmd.Quad -> quadTo(c.cx, c.cy, c.x, c.y)
                    is PathData.Cmd.Cubic -> cubicTo(c.c1x, c.c1y, c.c2x, c.c2y, c.x, c.y)
                    PathData.Cmd.Close -> close()
                }
            }
        }
    }
}
