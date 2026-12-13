package com.reelsblocker.app.ui.garden

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.reelsblocker.app.R
import com.reelsblocker.app.garden.GardenRules
import com.reelsblocker.app.garden.Plant
import com.reelsblocker.app.garden.PlantShapes
import com.reelsblocker.app.garden.SpeciesCatalog
import kotlin.math.max

/**
 * The garden: a forest meadow drawn from the 390 × 640 design, with plants standing at
 * fixed spots. Each page holds two clearings: the near meadow, then the pond clearing
 * behind it. Empty spots glow while a bloom is waiting to be planted.
 */
class GardenSceneView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Called with the global spot index when the user taps a glowing spot. */
    var onSpotTapped: ((Int) -> Unit)? = null

    private val scene = ContextCompat.getDrawable(context, R.drawable.garden_scene)!!
    private val painter = PlantPainter()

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
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * SCENE_H / SCENE_W).toInt())
    }

    private val k get() = width / SCENE_W

    override fun onDraw(canvas: Canvas) {
        scene.setBounds(0, 0, width, height)
        scene.draw(canvas)
        val k = k
        val glowing = waitingName != null
        for (it in items) {
            val x = it.x * k
            val y = it.y * k
            if (it.shapes != null) {
                val w = PLANT_BASE * it.scale * k
                val h = w * 160f / 120f
                // The design's soil line (151 of 160) sits on the spot.
                painter.draw(canvas, it.shapes, x, y + h * 9f / 160f, w)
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

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return spotAt(event.x, event.y) != null
            MotionEvent.ACTION_UP -> {
                val hit = spotAt(event.x, event.y) ?: return false
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onSpotTapped?.invoke(hit.spot)
                return true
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
