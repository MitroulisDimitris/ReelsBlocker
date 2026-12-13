package com.reelsblocker.app.garden

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * How a plant looks at a given growth, as simple shapes in a 120 × 160 box with the
 * soil line at y = 150. Plain Kotlin so it can be checked on the JVM; [PlantPainter]
 * turns the shapes into Canvas calls.
 */
object PlantShapes {

    enum class State { GROWING, WILTED, MENDED }

    sealed class Shape {
        /** An ellipse centred on (cx, cy), rotated [rot] degrees about its centre. */
        data class Oval(
            val cx: Float, val cy: Float, val rx: Float, val ry: Float, val rot: Float,
            val fill: Int, val stroke: Int = 0, val strokeW: Float = 0f, val alpha: Float = 1f
        ) : Shape()

        data class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val color: Int, val w: Float) : Shape()

        /** A quadratic curve drawn as a stroke (stems, the first sprout). */
        data class Curve(
            val x0: Float, val y0: Float, val cx: Float, val cy: Float, val x1: Float, val y1: Float,
            val color: Int, val w: Float
        ) : Shape()

        /** SVG path data in local units, placed by translate(tx, ty) then scale(scale). */
        data class PathShape(
            val d: String, val tx: Float, val ty: Float, val scale: Float,
            val fill: Int, val stroke: Int = 0, val strokeW: Float = 0f
        ) : Shape()
    }

    private enum class Flower { PETALS, CUP, SPIKE, CURL, BUDS, BELL, TREE, SWEPT }

    private class Spec(
        val stem: Int, val leaf: Int, val maxH: Float,
        val leaves: Int = 0, val leafLen: Float = 0f, val leafW: Float = 0f,
        val pairs: Boolean = false, val blades: Boolean = false,
        val flower: Flower,
        val petals: Int = 0, val petalLen: Float = 0f, val petalW: Float = 0f,
        val petal: Int = 0, val petalStroke: Int = 0, val center: Int = 0, val centerR: Float = 0f,
        val color: Int = 0, val inner: Int = 0, val tip: Int = 0, val fruit: Int = 0, val fruitR: Float = 2.3f
    )

    private fun c(hex: String): Int = (0xFF000000 or hex.removePrefix("#").toLong(16)).toInt()

    private val SPECS: Map<String, Spec> = mapOf(
        "daisy" to Spec(c("6E8F5E"), c("8DAA78"), 92f, 4, 20f, 0.42f, flower = Flower.PETALS,
            petals = 11, petalLen = 13f, petalW = 6f, petal = c("FFFDF7"), petalStroke = c("E3D6C4"),
            center = c("E9B949"), centerR = 5f),
        "tulip" to Spec(c("5E8A5A"), c("7FA36E"), 84f, 2, 36f, 0.28f, blades = true, flower = Flower.CUP,
            color = c("E07A6A"), inner = c("C9604F")),
        "lavender" to Spec(c("7C9471"), c("A3B597"), 100f, 6, 16f, 0.25f, pairs = true, flower = Flower.SPIKE,
            color = c("9B86C9")),
        "sunflower" to Spec(c("6F8D4F"), c("88A35E"), 116f, 4, 26f, 0.55f, flower = Flower.PETALS,
            petals = 16, petalLen = 15f, petalW = 6f, petal = c("F2C14E"), petalStroke = c("E0A93A"),
            center = c("6B4A2E"), centerR = 9f),
        "fern" to Spec(c("4F7D52"), c("6FA06C"), 96f, 12, 15f, 0.32f, pairs = true, flower = Flower.CURL),
        "basil" to Spec(c("5E8F55"), c("7DB06A"), 62f, 8, 20f, 0.62f, pairs = true, flower = Flower.BUDS,
            color = c("FFFDF7")),
        "snowdrop" to Spec(c("5E8A5A"), c("86A982"), 82f, 2, 32f, 0.22f, blades = true, flower = Flower.BELL,
            color = c("FFFDF7"), tip = c("8DB37E")),
        "cyclamen" to Spec(c("7A6A5A"), c("6F8F6A"), 70f, 2, 22f, 0.62f, blades = true, flower = Flower.SWEPT,
            color = c("D9668C"), inner = c("B84D72")),
        "crocus" to Spec(c("6F8F5E"), c("8DB07A"), 56f, 3, 30f, 0.2f, blades = true, flower = Flower.CUP,
            color = c("9B7BC9"), inner = c("F2C14E")),
        "poppy" to Spec(c("6F8D4F"), c("8FA868"), 98f, 2, 18f, 0.36f, flower = Flower.PETALS,
            petals = 5, petalLen = 14f, petalW = 13f, petal = c("E0563F"), petalStroke = c("C9452F"),
            center = c("2F2A26"), centerR = 3.6f),
        "aster" to Spec(c("5E8455"), c("7FA06E"), 80f, 4, 16f, 0.38f, flower = Flower.PETALS,
            petals = 18, petalLen = 11f, petalW = 3.4f, petal = c("A98BD6"), petalStroke = c("9073C2"),
            center = c("E9B949"), centerR = 4f),
        "olive" to Spec(c("8A6E55"), c("97A68E"), 74f, flower = Flower.TREE, fruit = c("55623F")),
        "lemon" to Spec(c("8A6E55"), c("6F9A5A"), 70f, flower = Flower.TREE, fruit = c("F2C94C"), fruitR = 2.9f)
    )

    val SOIL = c("D9C7AE")
    private val SEED = c("8A6E55")
    private val SPROUT = c("7FA36E")
    private val STITCH = c("F5EEE4")
    private val FADED_LEAF = c("BFAE96")
    private val FADED_PETAL = c("D8CBB8")
    private val FADED_CENTER = c("A89780")
    private val BELL_STROKE = c("D9CFC0")

    fun knows(speciesId: String) = speciesId in SPECS

    /** Shapes back to front. Unknown species draw as lavender. */
    fun build(speciesId: String, growth: Float, state: State, soil: Boolean = true): List<Shape> {
        val sp = SPECS[speciesId] ?: SPECS.getValue("lavender")
        val g = growth.coerceIn(0f, 1f)
        val wilted = state == State.WILTED
        val mended = state == State.MENDED
        fun fade(col: Int) = if (wilted) FADED_LEAF else col
        fun pc(col: Int) = if (wilted) FADED_PETAL else col

        val out = mutableListOf<Shape>()
        if (soil) out += Shape.Oval(60f, 151f, 26f, 6f, 0f, SOIL)

        val isSeed = g < 0.08f
        if (isSeed) {
            out += Shape.Oval(60f, 147f, 4.5f, 3.2f, 0f, SEED)
            if (g > 0.03f) out += Shape.Curve(60f, 146f, 59f, 141f, 62f, 138f, SPROUT, 2f)
            return out
        }

        // Stem: a quadratic curve from the soil to the crown.
        val stemG = min(1f, g / 0.85f)
        val h = sp.maxH * (0.15f + 0.85f * stemG)
        val p0x = 60f; val p0y = 150f
        val cx: Float; val cy: Float; val tx: Float; val ty: Float
        when {
            wilted -> { cx = 64f; cy = 150f - h * 0.95f; tx = 60f + h * 0.42f; ty = 150f - h * 0.62f }
            sp.flower == Flower.BELL || sp.flower == Flower.SWEPT -> {
                cx = 60f; cy = 150f - h * 1.15f; tx = 72f; ty = 150f - h * 0.86f
            }
            else -> { cx = 56f; cy = 150f - h * 0.55f; tx = 62f; ty = 150f - h }
        }
        fun bx(t: Float) = (1 - t) * (1 - t) * p0x + 2 * (1 - t) * t * cx + t * t * tx
        fun by(t: Float) = (1 - t) * (1 - t) * p0y + 2 * (1 - t) * t * cy + t * t * ty

        val stemW = when {
            sp.flower == Flower.TREE -> 6f
            sp.flower == Flower.PETALS && sp.petals > 12 -> 4f
            else -> 3f
        }
        out += Shape.Curve(p0x, p0y, cx, cy, tx, ty, fade(sp.stem), stemW)

        // Leaves along the stem.
        val leafG = min(1f, g / 0.7f)
        val total = if (sp.pairs) sp.leaves / 2 else sp.leaves
        val n = if (sp.pairs) (total * leafG).roundToInt() * 2 else (sp.leaves * leafG).roundToInt()
        val stitches = mutableListOf<Shape>()
        for (i in 0 until n) {
            val idx = if (sp.pairs) i / 2 else i
            val side = if (sp.pairs) (if (i % 2 == 1) 1 else -1) else (if (idx % 2 == 1) 1 else -1)
            val t = if (sp.blades) 0.05f + idx * 0.06f else 0.18f + (idx.toFloat() / max(1, total)) * 0.62f
            val px = bx(t); val py = by(t)
            val len = sp.leafLen * (1 - t * 0.35f) * (0.6f + 0.4f * leafG)
            var ang = if (sp.blades) (if (side > 0) -64f else -116f) else (if (side > 0) -32f else -148f)
            if (wilted) ang = if (sp.blades) (if (side > 0) -14f else -166f) else (if (side > 0) 40f else 140f)
            val rad = ang * PI.toFloat() / 180f
            val lcx = px + cos(rad) * len / 2
            val lcy = py + sin(rad) * len / 2
            val ry = len * sp.leafW / 2
            out += Shape.Oval(lcx, lcy, len / 2, ry, ang, fade(sp.leaf))
            if (mended && i == 0) stitches += stitchesAcross(lcx, lcy, rad, ry)
        }

        // Crown: the flower opens over the last 30% of growth.
        val s = ((g - 0.7f) / 0.3f).coerceIn(0f, 1f)
        if (sp.flower == Flower.TREE) {
            val cg = ((g - 0.25f) / 0.6f).coerceIn(0f, 1f)
            // A rounded crown of overlapping leaf clusters, with a darker layer beneath for depth.
            val blobs = listOf(
                Triple(0f, 0f, 14f), Triple(-14f, 4f, 11f), Triple(14f, 4f, 11f), Triple(-9f, -11f, 11f),
                Triple(9f, -11f, 11f), Triple(0f, -18f, 10f), Triple(-21f, -3f, 8f), Triple(21f, -3f, 8f)
            )
            val ccx = tx; val ccy = ty - 12
            val dark = shade(sp.leaf, 0.82f)
            for ((dx, dy, rr) in blobs) {
                out += Shape.Oval(ccx + dx * cg, ccy + dy * cg + 3f * cg, rr * cg + 0.5f, rr * cg + 0.5f, 0f, fade(dark))
            }
            for ((dx, dy, rr) in blobs) {
                out += Shape.Oval(ccx + dx * cg, ccy + dy * cg, rr * cg * 0.92f + 0.5f, rr * cg * 0.92f + 0.5f, 0f, fade(sp.leaf))
            }
            val r = 21f * cg
            if (mended) stitches += stitchesAcross(ccx + r * 0.7f, ccy + 3f, 70f * PI.toFloat() / 180f, 4f)
            if (s > 0.02f) {
                for ((dx, dy) in listOf(-13f to 2f, 10f to -10f, 17f to 5f, -5f to -17f, 3f to 7f, -19f to -6f)) {
                    out += Shape.Oval(ccx + dx, ccy + dy, sp.fruitR * s, sp.fruitR * s, 0f,
                        if (wilted) FADED_CENTER else sp.fruit)
                }
            }
        } else if (s > 0.02f) when (sp.flower) {
            Flower.PETALS -> {
                val len = sp.petalLen * s
                for (k in 0 until sp.petals) {
                    val a = k * 360f / sp.petals
                    // An ellipse beside the centre, rotated about the centre = rotate its centre too.
                    val rad = a * PI.toFloat() / 180f
                    out += Shape.Oval(tx + cos(rad) * len / 2, ty + sin(rad) * len / 2, len / 2,
                        sp.petalW * s / 2, a, pc(sp.petal), pc(sp.petalStroke), 0.8f)
                }
                out += Shape.Oval(tx, ty, sp.centerR * s, sp.centerR * s, 0f,
                    if (wilted) FADED_CENTER else sp.center)
            }
            Flower.CUP -> {
                out += Shape.PathShape("M-10 0 Q-13 -15 -7 -22 L-2 -13 L3 -22 Q12 -16 10 0 Q0 7 -10 0 Z",
                    tx, ty - 2, s, pc(sp.color))
                out += Shape.PathShape("M-3 -1 L0 -15 L3 -1 Z", tx, ty - 2, s, pc(sp.inner))
            }
            Flower.SPIKE -> for (j in 0 until 8) {
                out += Shape.Oval(tx + (if (j % 2 == 1) 2f else -2f) * s, ty - j * 4.6f * s,
                    3.2f * s, 4.2f * s, 0f, pc(sp.color))
            }
            Flower.CURL -> out += Shape.PathShape("M0 0 Q8 -6 4 -12 Q0 -17 -4 -12 Q-6 -8 -2 -7",
                tx, ty, 0.5f + 0.5f * s, 0, fade(sp.leaf), 3f)
            Flower.BUDS -> for ((dx, dy) in listOf(-4f to -3f, 3f to -5f, 0f to -8f)) {
                out += Shape.Oval(tx + dx * s, ty + dy * s, 2.6f * s, 2.6f * s, 0f, pc(sp.color))
            }
            Flower.BELL -> {
                out += Shape.Oval(tx, ty, 2.2f * s, 2.2f * s, 0f, if (wilted) FADED_LEAF else sp.tip)
                out += Shape.PathShape("M-6 0 Q-7 10 0 14 Q7 10 6 0 Q0 -3 -6 0 Z",
                    tx + 1, ty + 2, s, pc(sp.color), BELL_STROKE, 0.8f)
            }
            Flower.SWEPT -> {
                // Cyclamen: a nodding flower whose petals sweep back up.
                val k = 1.35f * s
                out += Shape.Oval(tx, ty + 2, 2.4f * k, 2.4f * k, 0f, pc(sp.inner))
                out += Shape.PathShape("M0 0 Q-10 -4 -9 -18 Q-3 -9 0 0 Z", tx, ty + 2, k, pc(sp.color))
                out += Shape.PathShape("M0 0 Q10 -4 9 -18 Q3 -9 0 0 Z", tx, ty + 2, k, pc(sp.color))
                out += Shape.PathShape("M0 0 Q-4 -10 0 -21 Q4 -10 0 0 Z", tx, ty + 2, k, pc(sp.inner))
            }
            Flower.TREE -> Unit
        }
        return out + stitches
    }

    private fun shade(col: Int, f: Float): Int {
        val r = ((col shr 16 and 0xFF) * f).toInt()
        val g = ((col shr 8 and 0xFF) * f).toInt()
        val b = ((col and 0xFF) * f).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Three short stitches across a leaf: the mark of a sprout that was nursed back. */
    private fun stitchesAcross(cx: Float, cy: Float, rad: Float, ry: Float): List<Shape> {
        val perp = rad + PI.toFloat() / 2
        val hl = ry + 1.2f
        return listOf(-3f, 0f, 3f).map { d ->
            val mx = cx + cos(rad) * d
            val my = cy + sin(rad) * d
            Shape.Line(mx - cos(perp) * hl, my - sin(perp) * hl, mx + cos(perp) * hl, my + sin(perp) * hl, STITCH, 1.4f)
        }
    }
}
