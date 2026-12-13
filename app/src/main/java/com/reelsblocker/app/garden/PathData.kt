package com.reelsblocker.app.garden

/**
 * A small parser for the SVG path data the plant drawings use: absolute M, L, Q, C and Z.
 * Kept in plain Kotlin so it can be unit tested, and so we don't depend on the
 * library-internal androidx PathParser.
 */
object PathData {

    sealed class Cmd {
        data class Move(val x: Float, val y: Float) : Cmd()
        data class Line(val x: Float, val y: Float) : Cmd()
        data class Quad(val cx: Float, val cy: Float, val x: Float, val y: Float) : Cmd()
        data class Cubic(
            val c1x: Float, val c1y: Float, val c2x: Float, val c2y: Float, val x: Float, val y: Float
        ) : Cmd()
        object Close : Cmd()
    }

    private val TOKEN = Regex("""[MLQCZ]|-?(?:\d+\.?\d*|\.\d+)""")

    fun parse(d: String): List<Cmd> {
        val leftover = d.replace(TOKEN, "").replace(Regex("""[\s,]"""), "")
        require(leftover.isEmpty()) { "Unsupported path data '$leftover' in: $d" }

        val tokens = TOKEN.findAll(d).map { it.value }.toList()
        val out = ArrayList<Cmd>()
        var i = 0
        var cmd = ""
        fun num(): Float {
            require(i < tokens.size && tokens[i][0] !in "MLQCZ") { "Missing number in: $d" }
            return tokens[i++].toFloat()
        }
        while (i < tokens.size) {
            if (tokens[i][0] in "MLQCZ") cmd = tokens[i++]
            when (cmd) {
                "M" -> { out += Cmd.Move(num(), num()); cmd = "L" } // extra pairs after M are lines
                "L" -> out += Cmd.Line(num(), num())
                "Q" -> out += Cmd.Quad(num(), num(), num(), num())
                "C" -> out += Cmd.Cubic(num(), num(), num(), num(), num(), num())
                "Z" -> { out += Cmd.Close; cmd = "" } // a number after Z is an error, not a loop
                else -> throw IllegalArgumentException("Path data must start with a command: $d")
            }
        }
        return out
    }
}
