package com.reelsblocker.app.ui.garden

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.Shader
import com.reelsblocker.app.garden.Season
import com.reelsblocker.app.garden.TimeOfDay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The garden's slow, living layer, drawn in the 390 × 640 design units of the garden scene:
 * a sky that follows the clock, drifting clouds, and rare visitors. Everything moves slowly
 * and only a little; creatures come now and then, not all the time.
 *
 * [t] is seconds since an arbitrary start. With [still] (Android's "Remove animations")
 * nothing moves and no visitors come.
 */
class GardenLife {
    var tod = TimeOfDay.DAY
    var season = Season.Kind.WINTER
    /** 0 new … 0.5 full … 1. */
    var moonPhase = 0.5
    var still = false
    /** Told when a shooting star crosses while the garden is on screen. */
    var onShootingStar: (() -> Unit)? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val skyPaint = Paint()
    private val tintPaint = Paint()
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var skyFor: TimeOfDay? = null

    // ── sky ─────────────────────────────────────────────────────────────────────

    private fun skyColors(tod: TimeOfDay) = when (tod) {
        TimeOfDay.DAWN -> intArrayOf(0xFFE4D7E0.toInt(), 0xFFF6E4D6.toInt())
        TimeOfDay.DAY -> intArrayOf(0xFFDCE7E3.toInt(), 0xFFF4ECE0.toInt())
        TimeOfDay.DUSK -> intArrayOf(0xFFE7BFA9.toInt(), 0xFFF4DEC6.toInt())
        TimeOfDay.NIGHT -> intArrayOf(0xFF26324A.toInt(), 0xFF4E5878.toInt())
    }

    /** Behind the scene: sky, sun or moon and stars, clouds. */
    fun drawSky(c: Canvas, t: Double) {
        if (skyFor != tod) {
            val (top, bottom) = skyColors(tod).let { it[0] to it[1] }
            skyPaint.shader = LinearGradient(0f, 0f, 0f, 320f, top, bottom, Shader.TileMode.CLAMP)
            skyFor = tod
        }
        c.drawRect(0f, 0f, 390f, 330f, skyPaint)
        when (tod) {
            TimeOfDay.NIGHT -> { drawStars(c, t); drawMoon(c, 292f, 120f, 20f) ; drawShootingStar(c, t) }
            TimeOfDay.DUSK -> drawSun(c, t, 300f, 214f, 30f, 0xFFF2B48A.toInt(), 0x55F2B48A)
            TimeOfDay.DAWN -> { drawSun(c, t, 92f, 210f, 28f, 0xFFF7D9C4.toInt(), 0x44F7D9C4); drawClouds(c, t, 0xCCFFF6F0.toInt()) }
            TimeOfDay.DAY -> { drawSun(c, t, 292f, 150f, 36f, 0xFFF7E3D0.toInt(), 0x40F7E3D0); drawClouds(c, t, 0xD9FFFFFF.toInt()) }
        }
        if (tod == TimeOfDay.DUSK) drawClouds(c, t, 0x99F6D8C6.toInt())
    }

    private fun drawSun(c: Canvas, t: Double, x: Float, y: Float, r: Float, color: Int, halo: Int) {
        val pulse = if (still) 1f else 1f + 0.04f * sin(t * 2 * PI / 8).toFloat()
        fill.color = halo
        c.drawCircle(x, y, r * 1.5f * pulse, fill)
        fill.color = color
        c.drawCircle(x, y, r, fill)
    }

    private val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
    }

    private fun drawMoon(c: Canvas, x: Float, y: Float, r: Float) {
        // 0 at new moon, 1 at full.
        val p = moonPhase
        val lit = (if (p <= 0.5) p / 0.5 else (1 - p) / 0.5).toFloat()
        val haloAlpha = (0x20 + 0x40 * lit).toInt()
        glow.shader = RadialGradient(x, y, r * 2.2f, intArrayOf(0xF3EBD3 or (haloAlpha shl 24), 0x00F3EBD3),
            floatArrayOf(0.4f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 2.2f, glow)
        // The lit part: the disc with a second disc cut out of it, slid left while waxing,
        // right while waning.
        c.saveLayer(x - r - 2f, y - r - 2f, x + r + 2f, y + r + 2f, null)
        fill.color = 0xFFF3EBD3.toInt()
        c.drawCircle(x, y, r, fill)
        if (lit < 0.97f) {
            val dx = 2 * r * lit * (if (p <= 0.5) -1 else 1)
            c.drawCircle(x + dx, y, r + 0.5f, cut)
        }
        c.restore()
    }

    private val stars = List(22) { i -> floatArrayOf((i * 97 % 380 + 5).toFloat(), (12 + i * 37 % 190).toFloat(), 2.5f + i % 4, i * 0.7f) }

    private fun drawStars(c: Canvas, t: Double) {
        for (s in stars) {
            val a = if (still) 0.8 else 0.45 + 0.45 * sin(2 * PI * t / s[2] + s[3])
            fill.color = 0xFFFFF6DC.toInt()
            fill.alpha = (a.coerceIn(0.1, 1.0) * 255).toInt()
            c.drawCircle(s[0], s[1], if (s[3].toInt() % 3 == 0) 1.6f else 1.1f, fill)
        }
        fill.alpha = 255
    }

    /** Seconds before the first shooting star of this visit. */
    private val starDelay = 30.0 + kotlin.random.Random.nextDouble(25.0)

    /** Now and then, a streak across the night sky (about once a minute). */
    private fun drawShootingStar(c: Canvas, t: Double) {
        if (still) return
        // About once a minute, but never right as the garden opens: it has to be waited for.
        val cycle = 53.0
        val tt = t - starDelay
        if (tt < 0) return
        val k = (tt % cycle) / 1.1  // the streak lasts 1.1 s
        if (k > 1.0) return
        onShootingStar?.invoke()
        val n = (tt / cycle).toInt()
        val x0 = 60f + (n * 83 % 220)
        val y0 = 30f + (n * 41 % 60)
        val x = x0 + 120f * k.toFloat()
        val y = y0 + 50f * k.toFloat()
        stroke.color = 0xFFFFF6DC.toInt()
        stroke.alpha = ((1 - k) * 230).toInt()
        stroke.strokeWidth = 1.6f
        c.drawLine(x - 26f, y - 11f, x, y, stroke)
        stroke.alpha = 255
    }

    private fun drawClouds(c: Canvas, t: Double, color: Int) {
        fill.color = color
        for ((i, row) in listOf(64f, 104f, 40f).withIndex()) {
            val period = 130.0 + i * 40
            val f = if (still) 0.3 + i * 0.3 else ((t / period + i * 0.37) % 1.0)
            val x = (-90 + f * 570).toFloat()
            val s = 1f - i * 0.2f
            c.drawOval(x - 34f * s, row - 9f * s, x + 34f * s, row + 9f * s, fill)
            c.drawOval(x - 18f * s, row - 17f * s, x + 14f * s, row + 5f * s, fill)
            c.drawOval(x + 2f * s, row - 13f * s, x + 26f * s, row + 5f * s, fill)
        }
    }

    // ── over the scene ──────────────────────────────────────────────────────────

    /** Dusk warms and night darkens the land; dawn lays a slow mist over the meadow. */
    fun drawTint(c: Canvas, t: Double) {
        when (tod) {
            TimeOfDay.NIGHT -> landTint(c, 0x7318223A)
            TimeOfDay.DUSK -> landTint(c, 0x24F09664)
            TimeOfDay.DAWN -> {
                fill.color = 0x40FFFFFF
                for (i in 0 until 3) {
                    val dx = if (still) 0f else (24 * sin(2 * PI * t / (40.0 + i * 13) + i)).toFloat()
                    val y = 300f + i * 34f
                    c.drawOval(-60f + dx, y - 14f, 450f + dx, y + 14f, fill)
                }
            }
            TimeOfDay.DAY -> Unit
        }
    }

    private var tintFor = 0

    /** Over the land only, fading in above the hills so no edge shows against the sky. */
    private fun landTint(c: Canvas, color: Int) {
        if (tintFor != color) {
            tintPaint.shader = LinearGradient(0f, 196f, 0f, 252f, color and 0x00FFFFFF, color, Shader.TileMode.CLAMP)
            tintFor = color
        }
        c.drawRect(0f, 196f, 390f, 640f, tintPaint)
    }

    /** How far a plant leans now, in degrees: about 1.5°, each plant out of step. */
    fun sway(i: Int, t: Double, gust: Float = 0f): Float {
        if (still) return 0f
        val period = 5.0 + (i % 3)
        return (1.5 * sin(2 * PI * t / period + i * 1.3)).toFloat() + gust
    }

    /** Fireflies at dusk and through the night. */
    fun drawFireflies(c: Canvas, t: Double) {
        if (tod != TimeOfDay.DUSK && tod != TimeOfDay.NIGHT) return
        for (i in 0 until 10) {
            val bx = 30f + (i * 71 % 330)
            val by = 330f + (i * 53 % 260)
            val x = bx + if (still) 0f else (14 * sin(t / (3.0 + i % 3) + i)).toFloat()
            val y = by + if (still) 0f else (10 * cos(t / (4.0 + i % 2) + i * 2)).toFloat()
            val a = if (still) 0.8 else (0.5 + 0.5 * sin(2 * PI * t / (2.5 + i % 4) + i)).coerceAtLeast(0.0)
            glow.shader = RadialGradient(x, y, 9f, 0x88F6E27A.toInt(), 0x00F6E27A, Shader.TileMode.CLAMP)
            glow.alpha = (a * 255).toInt()
            c.drawCircle(x, y, 9f, glow)
            fill.color = 0xFFFFF3A6.toInt()
            fill.alpha = (a * 255).toInt()
            c.drawCircle(x, y, 1.8f, fill)
        }
        fill.alpha = 255
    }

    /** Snow in winter, leaves in autumn. A light fall, never a storm. */
    fun drawWeather(c: Canvas, t: Double) {
        if (still) return
        when (season) {
            Season.Kind.WINTER -> {
                fill.color = 0xE6FFFFFF.toInt()
                for (i in 0 until 26) {
                    val speed = 14.0 + i % 5 * 4
                    val y = ((t * speed + i * 97) % 680) - 20
                    val x = (i * 151 % 390) + 10 * sin(t / 2.5 + i)
                    c.drawCircle(x.toFloat(), y.toFloat(), 1.3f + (i % 3) * 0.6f, fill)
                }
            }
            Season.Kind.AUTUMN -> {
                for (i in 0 until 6) {
                    val speed = 18.0 + i * 3
                    val y = ((t * speed + i * 113) % 700) - 30
                    val x = (i * 67 % 390) + 30 * sin(t / 3.0 + i)
                    c.save()
                    c.rotate((t * 40 + i * 60).toFloat() % 360, x.toFloat(), y.toFloat())
                    fill.color = if (i % 2 == 0) 0xFFD08A4E.toInt() else 0xFFC7A04A.toInt()
                    c.drawOval(x.toFloat() - 5f, y.toFloat() - 2.5f, x.toFloat() + 5f, y.toFloat() + 2.5f, fill)
                    c.restore()
                }
            }
            else -> Unit
        }
    }

    // ── visitors ────────────────────────────────────────────────────────────────

    /**
     * A bee in spring and summer daylight: every 20–30 s it flies in, visits a flower,
     * hovers, and leaves. [flowers] are flower heads in design units.
     */
    fun drawBee(c: Canvas, t: Double, flowers: List<PointF>) {
        if (still || tod != TimeOfDay.DAY) return
        if (season != Season.Kind.SPRING && season != Season.Kind.SUMMER) return
        val cycle = 26.0
        val n = (t / cycle).toInt()
        val k = t % cycle
        if (k > 10.0 || flowers.isEmpty()) return
        val target = flowers[n % flowers.size]
        val fromLeft = n % 2 == 0
        val sx = if (fromLeft) -20f else 410f
        val sy = 260f + (n * 37 % 120)
        val (x, y) = when {
            k < 3.5 -> lerpArc(sx, sy, target.x, target.y - 8f, (k / 3.5).toFloat())
            k < 6.5 -> (target.x + 3 * sin(k * 3).toFloat()) to (target.y - 8f + 2 * sin(k * 5).toFloat())
            else -> lerpArc(target.x, target.y - 8f, if (fromLeft) 410f else -20f, 230f, ((k - 6.5) / 3.5).toFloat())
        }
        drawBeeAt(c, x, y + 2 * sin(t * 9).toFloat(), t)
    }

    private fun lerpArc(x0: Float, y0: Float, x1: Float, y1: Float, f: Float): Pair<Float, Float> {
        val e = (1 - cos(f * PI)).toFloat() / 2
        return (x0 + (x1 - x0) * e) to (y0 + (y1 - y0) * e - 40f * sin(f * PI).toFloat())
    }

    private fun drawBeeAt(c: Canvas, x: Float, y: Float, t: Double) {
        val flap = abs(sin(t * 40)).toFloat()
        fill.color = 0xCCFFFFFF.toInt()
        c.drawOval(x - 4f, y - 6f - 3f * flap, x + 1f, y - 1f, fill)
        c.drawOval(x - 1f, y - 6f - 3f * flap, x + 4f, y - 1f, fill)
        fill.color = 0xFFE3B04B.toInt()
        c.drawOval(x - 5f, y - 3.5f, x + 5f, y + 3.5f, fill)
        stroke.color = 0xFF4A3B2A.toInt()
        stroke.strokeWidth = 1.2f
        c.drawLine(x - 1.5f, y - 3f, x - 1.5f, y + 3f, stroke)
        c.drawLine(x + 1.5f, y - 3f, x + 1.5f, y + 3f, stroke)
    }

    /** A butterfly drifts across in spring and summer daylight, about every 40 s. */
    fun drawButterfly(c: Canvas, t: Double) {
        if (still || tod != TimeOfDay.DAY) return
        if (season != Season.Kind.SPRING && season != Season.Kind.SUMMER) return
        val cycle = 41.0
        val k = (t + 17) % cycle
        if (k > 13.0) return
        val n = ((t + 17) / cycle).toInt()
        val f = (k / 13.0).toFloat()
        val x = if (n % 2 == 0) -20f + 430f * f else 410f - 430f * f
        val y = 300f + (n * 29 % 100) + 30f * sin(f * 2 * PI * 1.5).toFloat()
        val open = 0.3f + 0.7f * abs(sin(t * 7)).toFloat()
        fill.color = if (n % 2 == 0) 0xFFE8A0B4.toInt() else 0xFFF2C14E.toInt()
        c.drawOval(x - 7f * open, y - 6f, x, y + 1f, fill)
        c.drawOval(x, y - 6f, x + 7f * open, y + 1f, fill)
        c.drawOval(x - 5f * open, y, x, y + 5f, fill)
        c.drawOval(x, y, x + 5f * open, y + 5f, fill)
        fill.color = 0xFF4A3B2A.toInt()
        c.drawRect(x - 0.6f, y - 5f, x + 0.6f, y + 5f, fill)
    }

    /** In winter daylight a robin visits by the bench for a while, about every minute. */
    fun drawRobin(c: Canvas, t: Double) {
        if (season != Season.Kind.WINTER || tod != TimeOfDay.DAY) return
        val k = if (still) 5.0 else (t + 30) % 63.0
        if (k > 22.0) return
        val hop = if (!still && k < 1.0) (-14 * sin(k * PI)).toFloat() else 0f
        val peck = if (!still && (k % 6.0) in 3.0..3.4) 2f else 0f
        // On the ground in front of the bench, so it never lands on the sleeping cat.
        val x = 146f
        val y = 432f + hop
        fill.color = 0xFF7E6250.toInt()
        c.drawOval(x - 7f, y - 9f, x + 6f, y, fill)            // body
        c.drawCircle(x + 5f, y - 10f + peck, 4f, fill)          // head
        fill.color = 0xFFD9774B.toInt()
        c.drawCircle(x + 2.5f, y - 5f, 3.6f, fill)              // red breast
        fill.color = 0xFF2F2A26.toInt()
        c.drawCircle(x + 6f, y - 11f + peck, 0.9f, fill)        // eye
        fill.color = 0xFFE3B04B.toInt()
        path.reset()
        path.moveTo(x + 8.5f, y - 10.5f + peck); path.lineTo(x + 11f, y - 9.5f + peck); path.lineTo(x + 8.5f, y - 8.5f + peck); path.close()
        c.drawPath(path, fill)
        fill.color = 0xFF6A5242.toInt()
        c.drawOval(x - 11f, y - 7f, x - 5f, y - 4f, fill)       // tail
    }
}
