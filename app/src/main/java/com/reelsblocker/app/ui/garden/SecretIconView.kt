package com.reelsblocker.app.ui.garden

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.reelsblocker.app.garden.Secret
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * A small drawing of a secret on a 32 × 32 grid. Not found yet, it's a plain silhouette,
 * so the shape is a clue but not the answer.
 */
class SecretIconView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var secret: Secret = Secret.FROG
    private var found = true
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private val r = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun set(secret: Secret, found: Boolean) {
        this.secret = secret
        this.found = found
        invalidate()
    }

    private fun color(c: Long) = if (found) c.toInt() else SILHOUETTE

    override fun onDraw(canvas: Canvas) {
        val k = min(width, height) / 32f
        canvas.save()
        canvas.translate((width - 32f * k) / 2f, (height - 32f * k) / 2f)
        canvas.scale(k, k)
        draw32(canvas)
        canvas.restore()
    }

    private fun oval(c: Canvas, l: Float, t: Float, rr: Float, b: Float, col: Long) {
        if (!found && (col ushr 24) < 0xFF) return // glows aren't part of the silhouette
        fill.color = color(col); r.set(l, t, rr, b); c.drawOval(r, fill)
    }

    private fun poly(c: Canvas, col: Long, vararg p: Float) {
        path.reset(); path.moveTo(p[0], p[1])
        var i = 2
        while (i < p.size) { path.lineTo(p[i], p[i + 1]); i += 2 }
        path.close(); fill.color = color(col); c.drawPath(path, fill)
    }

    private fun draw32(c: Canvas) {
        when (secret) {
            Secret.FROG -> {
                oval(c, 4f, 15f, 28f, 27f, 0xFF7FA36B)
                oval(c, 7f, 9f, 15f, 17f, 0xFF7FA36B); oval(c, 17f, 9f, 25f, 17f, 0xFF7FA36B)
                if (found) { oval(c, 9.5f, 11.5f, 12.5f, 14.5f, 0xFF2F2A26); oval(c, 19.5f, 11.5f, 22.5f, 14.5f, 0xFF2F2A26) }
            }
            Secret.CAT -> {
                oval(c, 3f, 15f, 24f, 27f, 0xFF8F8A84)
                oval(c, 17f, 9f, 29f, 21f, 0xFF8F8A84)
                poly(c, 0xFF8F8A84, 18f, 12f, 19.5f, 5f, 23f, 10f)
                poly(c, 0xFF8F8A84, 23f, 10f, 26.5f, 5f, 28f, 12f)
            }
            Secret.OWL -> {
                oval(c, 8f, 7f, 24f, 29f, 0xFF7A6A58)
                poly(c, 0xFF7A6A58, 8f, 12f, 9f, 3f, 14f, 9f)
                poly(c, 0xFF7A6A58, 18f, 9f, 23f, 3f, 24f, 12f)
                if (found) { oval(c, 10f, 11f, 15.5f, 16.5f, 0xFFF2D27A); oval(c, 16.5f, 11f, 22f, 16.5f, 0xFFF2D27A) }
            }
            Secret.FIREFLIES -> {
                oval(c, 4f, 8f, 14f, 18f, 0x55F6E27A); oval(c, 7f, 11f, 11f, 15f, 0xFFE8CF5B)
                oval(c, 16f, 17f, 26f, 27f, 0x55F6E27A); oval(c, 19f, 20f, 23f, 24f, 0xFFE8CF5B)
                oval(c, 19f, 3f, 27f, 11f, 0x55F6E27A); oval(c, 21.5f, 5.5f, 24.5f, 8.5f, 0xFFE8CF5B)
            }
            Secret.SHOOTING_STAR -> {
                stroke.color = color(0xFFE3B04B); stroke.strokeWidth = 2.4f
                c.drawLine(4f, 28f, 16f, 16f, stroke)
                star(c, 22f, 11f, 8f, 0xFFE3B04B)
            }
            Secret.FOX -> {
                oval(c, 8f, 14f, 24f, 22f, 0xFFC9733F)
                oval(c, 20f, 14f, 31f, 19f, 0xFFC9733F)
                poly(c, 0xFFC9733F, 1f, 16f, 9f, 11f, 10f, 19f)
                poly(c, 0xFFC9733F, 5f, 12f, 7f, 6f, 9f, 11f)
                fill.color = color(0xFFC9733F)
                c.drawRect(10f, 21f, 11.6f, 27f, fill); c.drawRect(20f, 21f, 21.6f, 27f, fill)
                if (found) oval(c, 28f, 14.5f, 31f, 18.5f, 0xFFFFF9F2)
            }
            Secret.PLANT_STORY -> {
                fill.color = color(0xFF5F7F67); c.drawRect(15f, 14f, 17f, 29f, fill)
                c.save(); c.rotate(-35f, 21f, 11f); oval(c, 15f, 7f, 28f, 14f, 0xFF7FA36B); c.restore()
                c.save(); c.rotate(30f, 11f, 16f); oval(c, 4f, 13f, 16f, 19f, 0xFF7FA36B); c.restore()
            }
            Secret.FULL_MOON -> {
                oval(c, 2f, 2f, 30f, 30f, 0x33E8DFC4)
                oval(c, 5f, 5f, 27f, 27f, 0xFFE8DFC4)
                if (found) { oval(c, 10f, 10f, 15f, 15f, 0xFFD9CFB2); oval(c, 17f, 17f, 21f, 21f, 0xFFD9CFB2) }
            }
            Secret.NEW_YEAR -> {
                val cols = longArrayOf(0xFFE8A0B4, 0xFFF2C14E, 0xFF9DC7E3)
                for (i in 0 until 10) {
                    val a = 2 * Math.PI * i / 10
                    val x = 16f + 10f * cos(a).toFloat(); val y = 16f + 10f * sin(a).toFloat()
                    oval(c, x - 2f, y - 2f, x + 2f, y + 2f, cols[i % 3])
                }
                oval(c, 14f, 14f, 18f, 18f, 0xFFF2C14E)
            }
            Secret.PETALS -> {
                for ((i, p) in listOf(8f to 9f, 21f to 13f, 12f to 23f).withIndex()) {
                    c.save(); c.rotate(30f + i * 50f, p.first, p.second)
                    oval(c, p.first - 6f, p.second - 3f, p.first + 6f, p.second + 3f, 0xFFF2C4CE)
                    c.restore()
                }
            }
            Secret.LANTERN -> {
                if (found) oval(c, 6f, 2f, 26f, 22f, 0x55F6D27A)
                fill.color = color(0xFF6B5A48); c.drawRect(15f, 18f, 17f, 30f, fill)
                fill.color = color(0xFF4E4236); c.drawRect(10f, 5f, 22f, 8f, fill)
                fill.color = color(0xFFF2C14E); c.drawRoundRect(11f, 8f, 21f, 19f, 2f, 2f, fill)
            }
            Secret.RAINBOW -> {
                val cols = longArrayOf(0xFFE58C8A, 0xFFF2D88A, 0xFF9DC79A, 0xFF8FB3D9)
                stroke.strokeWidth = 2.6f
                for ((i, col) in cols.withIndex()) {
                    stroke.color = color(col)
                    val rr = 13f - i * 2.6f
                    r.set(16f - rr, 26f - rr, 16f + rr, 26f + rr)
                    c.drawArc(r, 180f, 180f, false, stroke)
                }
            }
            Secret.DEER -> {
                oval(c, 9f, 13f, 26f, 21f, 0xFFA07A58)
                fill.color = color(0xFFA07A58)
                for (x in floatArrayOf(11f, 14f, 21f, 24f)) c.drawRect(x - 0.9f, 19f, x + 0.9f, 29f, fill)
                stroke.color = color(0xFFA07A58); stroke.strokeWidth = 3f
                c.drawLine(11f, 16f, 7f, 8f, stroke)
                oval(c, 3f, 5f, 10f, 10f, 0xFFA07A58)
                stroke.strokeWidth = 1.2f
                c.drawLine(6f, 5f, 4f, 1f, stroke); c.drawLine(8f, 5f, 10f, 1f, stroke)
            }
            Secret.KOI -> {
                c.save(); c.rotate(-20f, 16f, 16f)
                oval(c, 5f, 11f, 24f, 21f, 0xFFE8875B)
                poly(c, 0xFFE8875B, 22f, 16f, 30f, 10f, 30f, 22f)
                if (found) oval(c, 9f, 13f, 14f, 17f, 0xFFFFF9F2)
                c.restore()
            }
            Secret.GUST -> {
                stroke.color = color(0xFF9DBA9E); stroke.strokeWidth = 2.4f
                for ((i, y) in floatArrayOf(10f, 16f, 22f).withIndex()) {
                    path.reset(); path.moveTo(3f + i * 2, y)
                    path.cubicTo(12f, y - 4f, 18f, y + 4f, 27f - i * 3, y)
                    c.drawPath(path, stroke)
                }
            }
        }
    }

    private fun star(c: Canvas, cx: Float, cy: Float, ro: Float, col: Long) {
        path.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) ro else ro * 0.45f
            val a = -Math.PI / 2 + i * Math.PI / 5
            val x = cx + rr * cos(a).toFloat(); val y = cy + rr * sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close(); fill.color = color(col); c.drawPath(path, fill)
    }

    private companion object {
        const val SILHOUETTE = 0xFFD8CCBB.toInt()
    }
}
