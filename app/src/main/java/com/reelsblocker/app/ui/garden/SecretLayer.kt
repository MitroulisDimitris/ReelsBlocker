package com.reelsblocker.app.ui.garden

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.reelsblocker.app.garden.Moon
import com.reelsblocker.app.garden.Secret
import com.reelsblocker.app.garden.TimeOfDay
import java.time.LocalDateTime
import java.time.Month
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * The garden's hidden things, drawn in the scene's 390 × 640 design units: a cat on the
 * bench, a frog in the pond, an owl in the pine, and the visitors that come as the garden
 * grows. Taps and sightings are reported once each through [onSeen]; the activity decides
 * whether that's a new find.
 */
class SecretLayer {
    var onSeen: ((Secret) -> Unit)? = null
    /** Secrets the garden has grown into; the others aren't drawn at all. */
    var unlocked: Set<Secret> = emptySet()
    /** A wilted sprout was nursed back in the last day: a rainbow in daylight. */
    var rainbow = false
    var still = false
    var tod = TimeOfDay.DAY
    var now: LocalDateTime = LocalDateTime.now()

    private val reported = mutableSetOf<Secret>()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    // Tap reactions, as start times in seconds (negative: not running).
    private val ripples = ArrayList<FloatArray>()  // x, y, start
    private val pondTaps = ArrayList<Double>()
    private var frogAt = -99.0
    private var catAt = -99.0
    private var owlAt = -99.0
    private var foxPausedAt = -99.0
    private var foxPauseX = 0f
    private var duskSince = -1.0

    private fun seen(s: Secret) {
        if (s !in unlocked || !reported.add(s)) return
        onSeen?.invoke(s)
    }

    private fun has(s: Secret) = s in unlocked

    // ── where things are ────────────────────────────────────────────────────────

    private fun inPond(x: Float, y: Float): Boolean {
        val dx = (x - 90f) / 64f
        val dy = (y - 440f) / 26f
        return dx * dx + dy * dy <= 1f
    }
    private fun onBench(x: Float, y: Float) = x in 156f..204f && y in 374f..414f
    private fun inPine(x: Float, y: Float) = x in 0f..64f && y in 390f..500f
    private fun onMoon(x: Float, y: Float) = abs(x - 292f) < 32f && abs(y - 120f) < 32f

    private fun foxX(t: Double): Float? {
        if (!has(Secret.FOX) || tod != TimeOfDay.DUSK || still) return null
        if (t - foxPausedAt < 2.4) return foxPauseX
        val k = (t + 20) % 70.0
        if (k > 9.0) return null
        return (410 - 440 * (k / 9.0)).toFloat()
    }

    /** True when a tap at this point (design units) belongs to a hidden thing. */
    fun hits(x: Float, y: Float, t: Double): Boolean =
        inPond(x, y) || onBench(x, y) || (tod == TimeOfDay.NIGHT && inPine(x, y)) ||
            (tod == TimeOfDay.NIGHT && onMoon(x, y)) ||
            foxX(t)?.let { abs(x - it) < 30f && abs(y - 470f) < 24f } == true

    fun tap(x: Float, y: Float, t: Double): Boolean {
        val fx = foxX(t)
        when {
            fx != null && abs(x - fx) < 30f && abs(y - 470f) < 24f -> {
                foxPausedAt = t; foxPauseX = fx
                seen(Secret.FOX)
            }
            inPond(x, y) -> {
                ripples += floatArrayOf(x, y, t.toFloat())
                pondTaps.removeAll { t - it > 10.0 }
                pondTaps += t
                if (pondTaps.size >= 3 && t - frogAt > 6.0) {
                    pondTaps.clear()
                    frogAt = t
                }
            }
            onBench(x, y) -> if (t - catAt > 3.0) { catAt = t }
            tod == TimeOfDay.NIGHT && inPine(x, y) -> if (t - owlAt > 3.5) { owlAt = t }
            tod == TimeOfDay.NIGHT && onMoon(x, y) -> if (Moon.isFull(now.toLocalDate())) seen(Secret.FULL_MOON)
            else -> return false
        }
        return true
    }

    /** Extra lean for every plant during a gust, in degrees. */
    fun gust(t: Double): Float {
        if (!has(Secret.GUST) || still) return 0f
        val k = (t + 40) % 160.0
        if (k > 3.5) return 0f
        seen(Secret.GUST)
        return (6 * sin(PI * k / 3.5)).toFloat()
    }

    // ── in the sky, behind the scene ───────────────────────────────────────────

    fun drawSky(c: Canvas, t: Double) {
        if (rainbow && tod == TimeOfDay.DAY && has(Secret.RAINBOW)) {
            val colors = intArrayOf(0x47E58C8A, 0x47F2B48A, 0x47F2D88A, 0x479DC79A, 0x478FB3D9, 0x47A99AD3)
            stroke.strokeWidth = 5f
            for ((i, col) in colors.withIndex()) {
                stroke.color = col
                val r = 150f - i * 5f
                rect.set(195f - r, 300f - r, 195f + r, 300f + r)
                c.drawArc(rect, 180f, 180f, false, stroke)
            }
            seen(Secret.RAINBOW)
        }
        if (tod == TimeOfDay.NIGHT && Moon.isFull(now.toLocalDate()) && has(Secret.FULL_MOON)) {
            glow.shader = RadialGradient(292f, 120f, 60f, 0x55FFF6DC, 0x00FFF6DC, Shader.TileMode.CLAMP)
            c.drawCircle(292f, 120f, 60f, glow)
        }
        if (newYear() && has(Secret.NEW_YEAR)) {
            drawFireworks(c, t)
            seen(Secret.NEW_YEAR)
        }
    }

    private fun newYear(): Boolean {
        val n = now
        return (n.month == Month.DECEMBER && n.dayOfMonth == 31 && n.hour == 23) ||
            (n.month == Month.JANUARY && n.dayOfMonth == 1 && n.hour == 0)
    }

    private fun drawFireworks(c: Canvas, t: Double) {
        val colors = intArrayOf(0xFFF2C14E.toInt(), 0xFFE8A0B4.toInt(), 0xFF9DC7E3.toInt(), 0xFFFFF6DC.toInt())
        for (b in 0 until 3) {
            val period = 2.6 + b * 0.7
            val k = if (still) 0.6 else ((t + b * 1.1) % period) / period
            val n = ((t + b * 1.1) / period).toInt() + b * 7
            val cx = 70f + (n * 89 % 250)
            val cy = 50f + (n * 37 % 110)
            val r = (36 * k).toFloat()
            fill.color = colors[n % colors.size]
            fill.alpha = ((1 - k) * 255).toInt()
            for (i in 0 until 12) {
                val a = 2 * PI * i / 12
                c.drawCircle(cx + r * kotlin.math.cos(a).toFloat(), cy + r * sin(a).toFloat(), 1.8f, fill)
            }
        }
        fill.alpha = 255
    }

    // ── on the ground, before the plants ───────────────────────────────────────

    fun drawGround(c: Canvas, t: Double) {
        drawCat(c, t)
        drawPond(c, t)
        drawDeer(c, t)
        drawFox(c, t)
    }

    private fun drawLantern(c: Canvas, t: Double) {
        if (!has(Secret.LANTERN)) return
        val x = 268f
        val y = 362f
        fill.color = 0xFF6B5A48.toInt()
        c.drawRect(x - 1f, y - 26f, x + 1f, y, fill)
        val lit = tod == TimeOfDay.DUSK || tod == TimeOfDay.NIGHT
        if (lit) {
            val flicker = if (still) 1f else 0.9f + 0.1f * sin(t * 7).toFloat()
            glow.shader = RadialGradient(x, y - 30f, 30f, 0x99F6D27A.toInt(), 0x00F6D27A, Shader.TileMode.CLAMP)
            glow.alpha = (flicker * 255).toInt()
            c.drawCircle(x, y - 30f, 30f, glow)
            glow.alpha = 255
            seen(Secret.LANTERN)
        }
        fill.color = if (lit) 0xFFF6D27A.toInt() else 0xFFD8CCBB.toInt()
        c.drawRoundRect(x - 4f, y - 35f, x + 4f, y - 25f, 1.5f, 1.5f, fill)
        fill.color = 0xFF4E4236.toInt()
        c.drawRect(x - 5f, y - 37f, x + 5f, y - 35f, fill)
    }

    private fun drawCat(c: Canvas, t: Double) {
        val awake = t - catAt in 0.0..2.6
        if (awake && t - catAt > 0.8) seen(Secret.CAT)
        val breathe = if (still || awake) 1f else 1f + 0.05f * sin(t * 2 * PI / 3.5).toFloat()
        val x = 184f
        val y = 397f
        fill.color = 0xFF8F8A84.toInt()
        c.drawOval(x - 11f, y - 9f * breathe, x + 8f, y, fill)             // curled body
        c.drawOval(x - 14f, y - 4f, x - 4f, y, fill)                          // tail around
        val hx = x + 7f
        val hy = if (awake) y - 13f else y - 5f
        c.drawCircle(hx, hy, 5f, fill)                                         // head
        path.reset()
        path.moveTo(hx - 4.5f, hy - 2f); path.lineTo(hx - 3f, hy - 8f); path.lineTo(hx - 0.5f, hy - 4f)
        path.moveTo(hx + 0.5f, hy - 4f); path.lineTo(hx + 3f, hy - 8f); path.lineTo(hx + 4.5f, hy - 2f)
        c.drawPath(path, fill)                                                 // ears
        if (awake) {
            fill.color = 0xFFE8D27A.toInt()
            c.drawCircle(hx - 2f, hy, 1.1f, fill); c.drawCircle(hx + 2f, hy, 1.1f, fill)
            bubble(c, hx + 2f, hy - 16f, "mrrp?")
        } else {
            stroke.color = 0xFF5E5A55.toInt(); stroke.strokeWidth = 0.8f
            c.drawLine(hx - 3f, hy, hx - 1f, hy, stroke); c.drawLine(hx + 1f, hy, hx + 3f, hy, stroke)
            if (!still) {
                val k = (t % 4.0) / 4.0
                text.color = 0xFF6E645B.toInt()
                text.alpha = (sin(k * PI) * 200).toInt()
                text.textSize = 8f
                c.drawText("z", hx + 6f + 4f * k.toFloat(), hy - 6f - 12f * k.toFloat(), text)
                text.alpha = 255
                text.textSize = 11f
            }
        }
    }

    private fun drawPond(c: Canvas, t: Double) {
        // Ripples from taps.
        ripples.removeAll { t - it[2] > 1.6 }
        for (r in ripples) {
            val k = ((t - r[2]) / 1.6).toFloat()
            stroke.color = 0xFFFFFFFF.toInt()
            stroke.alpha = ((1 - k) * 200).toInt()
            stroke.strokeWidth = 1.2f
            rect.set(r[0] - 4f - 22f * k, r[1] - 1.5f - 7f * k, r[0] + 4f + 22f * k, r[1] + 1.5f + 7f * k)
            c.drawOval(rect, stroke)
        }
        stroke.alpha = 255
        // The frog peeks out after the third tap.
        val f = t - frogAt
        if (f in 0.0..4.5) {
            val rise = min(1.0, min(f / 0.6, (4.5 - f) / 0.6)).toFloat()
            val x = 120f
            val y = 444f - 7f * rise
            c.save()
            c.clipRect(x - 14f, y - 12f, x + 14f, 442f)
            fill.color = 0xFF7FA36B.toInt()
            c.drawOval(x - 9f, y - 4f, x + 9f, y + 6f, fill)
            c.drawCircle(x - 4.5f, y - 4f, 3.2f, fill); c.drawCircle(x + 4.5f, y - 4f, 3.2f, fill)
            fill.color = 0xFF2F2A26.toInt()
            c.drawCircle(x - 4.5f, y - 4.5f, 1.3f, fill); c.drawCircle(x + 4.5f, y - 4.5f, 1.3f, fill)
            c.restore()
            if (f > 0.8 && f < 3.6) bubble(c, x + 6f, y - 18f, "ribbit")
            if (f > 1.0) seen(Secret.FROG)
        }
        // Now and then a koi leaps, once the garden is big.
        if (has(Secret.KOI) && !still && tod != TimeOfDay.NIGHT) {
            val k = (t + 11) % 47.0
            if (k < 1.4) {
                val p = (k / 1.4).toFloat()
                val x = 66f + 44f * p
                val y = 440f - 34f * sin(p * PI).toFloat()
                c.save()
                c.rotate(-60f + 120f * p, x, y)
                fill.color = 0xFFE8875B.toInt()
                c.drawOval(x - 8f, y - 3f, x + 8f, y + 3f, fill)
                path.reset(); path.moveTo(x - 7f, y); path.lineTo(x - 13f, y - 4f); path.lineTo(x - 13f, y + 4f); path.close()
                c.drawPath(path, fill)
                fill.color = 0xFFFFF9F2.toInt()
                c.drawCircle(x + 2f, y - 0.5f, 1.8f, fill)
                c.restore()
                if (p > 0.3) seen(Secret.KOI)
            }
        }
    }

    private fun drawOwl(c: Canvas, t: Double) {
        val o = t - owlAt
        val x = 30f
        val y = 446f
        if (o in 0.0..3.2) {
            fill.color = 0xFF7A6A58.toInt()
            c.drawOval(x - 8f, y - 10f, x + 8f, y + 10f, fill)
            path.reset()
            path.moveTo(x - 8f, y - 6f); path.lineTo(x - 7f, y - 14f); path.lineTo(x - 3f, y - 9f)
            path.moveTo(x + 3f, y - 9f); path.lineTo(x + 7f, y - 14f); path.lineTo(x + 8f, y - 6f)
            c.drawPath(path, fill)
            fill.color = 0xFFF2D27A.toInt()
            c.drawCircle(x - 3.5f, y - 4f, 2.6f, fill); c.drawCircle(x + 3.5f, y - 4f, 2.6f, fill)
            fill.color = 0xFF2F2A26.toInt()
            c.drawCircle(x - 3.5f, y - 4f, 1.1f, fill); c.drawCircle(x + 3.5f, y - 4f, 1.1f, fill)
            bubble(c, x + 18f, y - 22f, "hoo… hoo")
            if (o > 0.8) seen(Secret.OWL)
        } else {
            // Just two eyes in the dark, blinking now and then.
            val blink = !still && (t % 5.0) < 0.18
            if (!blink) {
                fill.color = 0xFFF2D27A.toInt()
                c.drawCircle(x - 3.5f, y - 4f, 1.6f, fill); c.drawCircle(x + 3.5f, y - 4f, 1.6f, fill)
            }
        }
    }

    private fun drawDeer(c: Canvas, t: Double) {
        if (!has(Secret.DEER) || (tod != TimeOfDay.DAWN && tod != TimeOfDay.DUSK)) return
        val k = if (still) 10.0 else (t + 5) % 90.0
        if (k > 32.0) return
        val a = min(1.0, min(k / 2.0, (32.0 - k) / 2.0)).toFloat()
        val x = 336f
        val y = 474f
        val graze = !still && (k % 9.0) in 4.0..7.0
        fill.color = 0xFFA07A58.toInt()
        fill.alpha = (a * 255).toInt()
        c.drawOval(x - 13f, y - 22f, x + 9f, y - 10f, fill)                 // body
        for (lx in floatArrayOf(-10f, -6f, 3f, 7f)) c.drawRect(x + lx, y - 12f, x + lx + 1.8f, y, fill)
        val hx = if (graze) x - 16f else x - 15f
        val hy = if (graze) y - 4f else y - 28f
        stroke.color = 0xFFA07A58.toInt(); stroke.alpha = fill.alpha; stroke.strokeWidth = 3.5f
        c.drawLine(x - 10f, y - 18f, hx, hy, stroke)                         // neck
        c.drawOval(hx - 4f, hy - 3f, hx + 3f, hy + 3f, fill)                  // head
        fill.color = 0xFFFFF9F2.toInt(); fill.alpha = (a * 255).toInt()
        c.drawCircle(x + 9f, y - 17f, 2f, fill)                               // white tail
        fill.alpha = 255; stroke.alpha = 255
        if (a > 0.6) seen(Secret.DEER)
    }

    private fun drawFox(c: Canvas, t: Double) {
        val x = foxX(t) ?: return
        val paused = t - foxPausedAt < 2.4
        val y = 476f
        val step = if (paused) 0f else sin(t * 14).toFloat()
        fill.color = 0xFFC9733F.toInt()
        c.drawOval(x - 9f, y - 13f, x + 9f, y - 5f, fill)                     // body
        for ((i, lx) in floatArrayOf(-7f, -3f, 4f, 7f).withIndex()) {
            val sw = if (i % 2 == 0) step * 1.5f else -step * 1.5f
            c.drawRect(x + lx + sw, y - 6f, x + lx + sw + 1.6f, y, fill)
        }
        c.drawOval(x + 7f, y - 13f, x + 24f, y - 8f, fill)                    // bushy tail, behind
        fill.color = 0xFFFFF9F2.toInt()
        c.drawCircle(x + 23f, y - 10.5f, 2.4f, fill)                           // white tip
        fill.color = 0xFFC9733F.toInt()
        val hx = x - 11f
        val hy = y - 14f
        path.reset()
        path.moveTo(hx - 6f, hy + 2f); path.lineTo(hx + 3f, hy - 3f); path.lineTo(hx + 4f, hy + 5f); path.close()
        path.moveTo(hx - 1f, hy - 2f); path.lineTo(hx + 1f, hy - 8f); path.lineTo(hx + 3f, hy - 3f); path.close()
        c.drawPath(path, fill)
        if (paused) {
            fill.color = 0xFF2F2A26.toInt()
            c.drawCircle(hx, hy, 0.9f, fill)
        }
    }

    /**
     * Over the night tint, so lights stay bright: the lantern, the owl's eyes, and petals
     * on the spring equinox. [onScreenSince] is when the garden came on screen, in [t]'s seconds.
     */
    fun drawOver(c: Canvas, t: Double, onScreenSince: Double) {
        drawLantern(c, t)
        if (tod == TimeOfDay.NIGHT) drawOwl(c, t)
        if (has(Secret.PETALS) && now.month == Month.MARCH && now.dayOfMonth in 19..21 && !still) {
            fill.color = 0xFFF2C4CE.toInt()
            for (i in 0 until 10) {
                val y = ((t * (16 + i % 4 * 3) + i * 89) % 700) - 30
                val x = (i * 43 % 390) + 26 * sin(t / 2.7 + i)
                c.save()
                c.rotate((t * 50 + i * 40).toFloat() % 360, x.toFloat(), y.toFloat())
                c.drawOval(x.toFloat() - 3.5f, y.toFloat() - 2f, x.toFloat() + 3.5f, y.toFloat() + 2f, fill)
                c.restore()
            }
            seen(Secret.PETALS)
        }
        if ((tod == TimeOfDay.DUSK || tod == TimeOfDay.NIGHT) && t - onScreenSince > 3.0) seen(Secret.FIREFLIES)
    }

    /** Called when the night sky's shooting star is drawn. */
    fun shootingStarSeen() = seen(Secret.SHOOTING_STAR)

    private fun bubble(c: Canvas, x: Float, y: Float, s: String) {
        val w = text.measureText(s) + 12f
        fill.color = 0xF2FFF9F2.toInt()
        c.drawRoundRect(x - w / 2, y - 11f, x + w / 2, y + 5f, 8f, 8f, fill)
        text.color = 0xFF3E4A40.toInt()
        c.drawText(s, x, y + 1f, text)
    }
}
