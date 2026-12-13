package com.reelsblocker.app.ui.garden

import android.annotation.SuppressLint
import android.content.Context
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.reelsblocker.app.R
import com.reelsblocker.app.garden.GardenRules
import com.reelsblocker.app.garden.Moon
import com.reelsblocker.app.garden.Plant
import com.reelsblocker.app.garden.PlantShapes
import com.reelsblocker.app.garden.Season
import com.reelsblocker.app.garden.SpeciesCatalog
import com.reelsblocker.app.garden.TimeOfDay
import java.time.LocalDateTime
import kotlin.math.max

/**
 * The garden: a forest meadow drawn from the 390 × 640 design, with plants standing at
 * fixed spots. Each page holds two clearings: the near meadow, then the pond clearing
 * behind it. Empty spots glow while a bloom is waiting to be planted.
 *
 * It's alive, slowly: the sky follows the clock, plants sway, and visitors come now and
 * then ([GardenLife]). Frames are drawn only while the view is on screen, about 30 a
 * second; with Android's "Remove animations" it stays still.
 */
class GardenSceneView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Called with the global spot index when the user taps a glowing spot. */
    var onSpotTapped: ((Int) -> Unit)? = null
    /** Called when the user taps one of their plants (it rustles). */
    var onPlantTapped: ((Plant) -> Unit)? = null
    /** The hidden things; the activity tells it what's unlocked and listens for finds. */
    val secrets = SecretLayer()
    /** The time of day the sky is showing. */
    val timeOfDay: TimeOfDay get() = life.tod

    private val scene = ContextCompat.getDrawable(context, R.drawable.garden_scene)!!
    /** The scene drawable is slow to draw; it's rendered once per size. */
    private var sceneBitmap: Bitmap? = null
    private val painter = PlantPainter()
    private val life = GardenLife()
    private val t0 = SystemClock.uptimeMillis()
    private var lastClockCheck = 0L
    private val flowers = mutableListOf<android.graphics.PointF>()
    private var onScreenSince = 0.0
    /** After a tap, frames keep coming for a few seconds even when animations are off. */
    private var busyUntil = 0.0
    /** Spot → when it was tapped, in seconds; it rustles for a moment. */
    private val rustles = HashMap<Int, Double>()

    init {
        life.onShootingStar = { secrets.shootingStarSeen() }
    }

    private fun seconds() = (SystemClock.uptimeMillis() - t0) / 1000.0

    private fun rustle(spot: Int, t: Double): Float {
        val r = rustles[spot] ?: return 0f
        val k = t - r
        if (k > 1.2) { rustles.remove(spot); return 0f }
        return (5 * (1 - k / 1.2) * kotlin.math.sin(k * 18)).toFloat()
    }

    private var plants: Map<Int, Plant> = emptyMap()
    private var freeSpots: Set<Int> = emptySet()
    private var waitingName: String? = null
    var page = 0
        private set

    private class Item(val spot: Int, val x: Float, val y: Float, val scale: Float, val shapes: List<PlantShapes.Shape>?)
    private var items: List<Item> = emptyList()

    private val ringFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
    }

    private val a11y = SceneA11y()

    init {
        ViewCompat.setAccessibilityDelegate(this, a11y)
    }

    fun setGarden(plants: List<Plant>, freeSpots: List<Int>, waitingSpecies: String?, page: Int) {
        this.plants = plants.associateBy { it.spot }
        this.freeSpots = freeSpots.toSet()
        this.waitingName = waitingSpecies?.let { SpeciesCatalog[it]?.name?.lowercase() ?: it }
        this.page = page
        rebuildItems()
        contentDescription = describe()
        a11y.invalidateRoot()
        invalidate()
    }

    /** Reads the clock and the moon; cheap, done once a minute while drawing. */
    private fun updateSky() {
        val now = LocalDateTime.now()
        life.tod = com.reelsblocker.app.garden.Garden.timeOfDay(context)
        life.season = Season.of(now.toLocalDate()).kind
        life.moonPhase = Moon.phase(System.currentTimeMillis())
        secrets.now = now
        secrets.tod = life.tod
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sceneBitmap?.recycle()
        sceneBitmap = null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        sceneBitmap?.recycle()
        sceneBitmap = null
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        // Coming back to the app: the clock may have moved on, and the frame loop restarts.
        if (visibility == VISIBLE) { lastClockCheck = 0L; onScreenSince = seconds(); invalidate() }
    }

    private fun sceneBitmap(): Bitmap? {
        if (width <= 0 || height <= 0) return null
        sceneBitmap?.let { return it }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            scene.setBounds(0, 0, width, height)
            scene.draw(Canvas(it))
            sceneBitmap = it
        }
    }

    private fun rebuildItems() {
        val first = page * SPOTS_PER_PAGE
        val out = mutableListOf<Item>()
        for (local in 0 until SPOTS_PER_PAGE) {
            val spot = first + local
            val (x, y) = POSITIONS[local]
            val scale = 0.5f + 0.5f * max(0f, y - 290f) / 340f
            val plant = plants[spot]
            when {
                plant != null -> out += Item(spot, x, y, scale, PlantShapes.build(
                    plant.speciesId, 1f,
                    if (plant.mended) PlantShapes.State.MENDED else PlantShapes.State.GROWING,
                    soil = false
                ))
                spot in freeSpots -> out += Item(spot, x, y, scale, null)
            }
        }
        items = out.sortedBy { it.y }
        // Flower heads, for the bees to visit (design units).
        flowers.clear()
        for (it in items) if (it.shapes != null) {
            val h = PLANT_BASE * it.scale * 160f / 120f
            flowers += android.graphics.PointF(it.x, it.y - h * 0.62f)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * SCENE_H / SCENE_W).toInt())
    }

    private val k get() = width / SCENE_W

    override fun onDraw(canvas: Canvas) {
        val nowMs = SystemClock.uptimeMillis()
        if (nowMs - lastClockCheck > 60_000L || lastClockCheck == 0L) {
            updateSky()
            lastClockCheck = nowMs
        }
        life.still = !ValueAnimator.areAnimatorsEnabled()
        secrets.still = life.still
        val t = (nowMs - t0) / 1000.0
        val k = k

        canvas.save()
        canvas.scale(k, k)
        life.drawSky(canvas, t)
        secrets.drawSky(canvas, t)
        canvas.restore()
        sceneBitmap()?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        canvas.save()
        canvas.scale(k, k)
        life.drawRobin(canvas, t)
        secrets.drawGround(canvas, t)
        canvas.restore()
        val gust = secrets.gust(t)

        val glowing = waitingName != null
        for ((i, it) in items.withIndex()) {
            val x = it.x * k
            val y = it.y * k
            if (it.shapes != null) {
                val w = PLANT_BASE * it.scale * k
                val h = w * 160f / 120f
                // The design's soil line (151 of 160) sits on the spot.
                painter.draw(canvas, it.shapes, x, y + h * 9f / 160f, w,
                    life.sway(it.spot + i, t, gust) + rustle(it.spot, t))
            } else {
                val rw = 44f * it.scale * k
                val rh = rw * 0.42f
                if (glowing) {
                    ringFill.color = 0x73FFF9F2
                    canvas.drawOval(x - rw / 2, y - rh / 2, x + rw / 2, y + rh / 2, ringFill)
                }
                ringStroke.color = if (glowing) 0xFFFFF9F2.toInt() else 0x99FFF9F2.toInt()
                ringStroke.strokeWidth = 2f * resources.displayMetrics.density
                canvas.drawOval(x - rw / 2, y - rh / 2, x + rw / 2, y + rh / 2, ringStroke)
            }
        }

        canvas.save()
        canvas.scale(k, k)
        life.drawTint(canvas, t)
        life.drawWeather(canvas, t)
        life.drawFireflies(canvas, t)
        life.drawBee(canvas, t, flowers)
        life.drawButterfly(canvas, t)
        secrets.drawOver(canvas, t, onScreenSince)
        canvas.restore()

        // Next frame, about 30 a second, only while something can move.
        if (!life.still || t < busyUntil) postInvalidateDelayed(FRAME_MS)
    }

    private fun hitRect(it: Item, out: Rect) {
        // Generous: at least 48dp square around the spot.
        val k = k
        val half = max(24f * resources.displayMetrics.density, 30f * it.scale * k)
        out.set((it.x * k - half).toInt(), (it.y * k - half).toInt(), (it.x * k + half).toInt(), (it.y * k + half).toInt())
    }

    private fun spotAt(px: Float, py: Float): Item? {
        if (waitingName == null) return null
        val r = Rect()
        return items.filter { it.shapes == null }
            .filter { hitRect(it, r); r.contains(px.toInt(), py.toInt()) }
            .minByOrNull { (it.x * k - px).let { d -> d * d } + (it.y * k - py).let { d -> d * d } }
    }

    /** The planted plant under a touch, nearest first. */
    private fun plantAt(px: Float, py: Float): Item? {
        val k = k
        return items.filter { it.shapes != null && plants[it.spot] != null }
            .filter {
                val w = PLANT_BASE * it.scale * k
                val h = w * 160f / 120f
                px in it.x * k - w * 0.32f..it.x * k + w * 0.32f && py in it.y * k - h * 0.8f..it.y * k + 6f * k
            }
            .maxByOrNull { it.y } // the one in front
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val k = k
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return spotAt(event.x, event.y) != null ||
                plantAt(event.x, event.y) != null ||
                secrets.hits(event.x / k, event.y / k, seconds())
            MotionEvent.ACTION_UP -> {
                spotAt(event.x, event.y)?.let { hit ->
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    onSpotTapped?.invoke(hit.spot)
                    return true
                }
                // The pond, the bench and the others come first: a plant in front of the
                // pond shouldn't swallow the taps that wake the frog.
                if (secrets.tap(event.x / k, event.y / k, seconds())) {
                    busyUntil = seconds() + 6
                    invalidate()
                    return true
                }
                plantAt(event.x, event.y)?.let { hit ->
                    rustles[hit.spot] = seconds()
                    busyUntil = seconds() + 2
                    plants[hit.spot]?.let { p -> onPlantTapped?.invoke(p) }
                    invalidate()
                    return true
                }
                return false
            }
        }
        return super.onTouchEvent(event)
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        a11y.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    private fun describe(): String {
        val first = page * SPOTS_PER_PAGE
        val here = plants.values.filter { it.spot in first until first + SPOTS_PER_PAGE }
        val names = here.groupingBy { SpeciesCatalog[it.speciesId]?.name ?: it.speciesId }.eachCount()
            .entries.joinToString { (n, c) -> if (c > 1) "$c ${n.lowercase()}s" else n.lowercase() }
        return if (here.isEmpty()) "An empty forest meadow" else "A forest meadow with $names"
    }

    /** Lets TalkBack users find and plant in the glowing spots. */
    private inner class SceneA11y : ExploreByTouchHelper(this) {
        private val r = Rect()
        private fun planting() = if (waitingName != null) items.filter { it.shapes == null } else emptyList()

        override fun getVirtualViewAt(x: Float, y: Float): Int = spotAt(x, y)?.spot ?: INVALID_ID

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            planting().sortedBy { it.spot }.forEach { ids += it.spot }
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val it = items.firstOrNull { item -> item.spot == id }
            if (it == null) {
                node.contentDescription = ""
                node.setBoundsInParent(Rect(0, 0, 1, 1))
                return
            }
            hitRect(it, r)
            node.setBoundsInParent(r)
            node.contentDescription = "Plant your $waitingName here, spot ${id % SPOTS_PER_PAGE + 1}"
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, args: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            if (planting().none { it.spot == id }) return false
            onSpotTapped?.invoke(id)
            return true
        }
    }

    companion object {
        private const val FRAME_MS = 33L
        const val SCENE_W = 390f
        const val SCENE_H = 640f
        /** Plant width at the front of the scene, in design units. */
        private const val PLANT_BASE = 110f
        const val SPOTS_PER_PAGE = GardenRules.CLEARING_SIZE * 2

        /** Near meadow (first clearing of a page), then the pond clearing behind it. */
        private val POSITIONS: List<Pair<Float, Float>> = listOf(
            292f to 464f, 345f to 440f, 120f to 500f, 160f to 530f, 182f to 596f,
            112f to 578f, 318f to 534f, 282f to 600f, 128f to 632f,
            40f to 318f, 96f to 306f, 150f to 322f, 290f to 312f, 345f to 322f,
            70f to 372f, 130f to 366f, 292f to 372f, 350f to 380f
        )

        fun pageOf(spot: Int) = spot / SPOTS_PER_PAGE
    }
}
