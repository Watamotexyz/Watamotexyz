package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * @param squares for each dark square, numbered like in [DraughtsRules]: 1 and 2 for a light man and a light
 * king, -1 and -2 for dark ones, 0 for nothing
 * @param unclear squares that something passes over
 * @param marks those with a yellow edge: where the last piece came from and went to
 */
class DraughtsSight(val rules: DraughtsRules, val squares: IntArray, val unclear: Set<Int>, val marks: List<Int>) {
    fun isLike(o: DraughtsSight?) = o != null && rules == o.rules && squares.contentEquals(o.squares) && unclear == o.unclear

    /** The color at the bottom when a game starts, 1 for the light one, or 0. */
    val starts: Int get() {
        val color = squares[rules.squares - 1]
        val isStart = abs(color) == 1 && unclear.isEmpty() && squares.indices.all {
            squares[it] == if (it < rules.men) -color else if (it >= rules.squares - rules.men) color else 0
        }
        return if (isStart) color else 0
    }

    /** @param mine my color */
    fun board(mine: Int, isMyTurn: Boolean): DraughtsBoard {
        fun those(piece: Int) = squares.indices.fold(0L) { all, i -> if (squares[i] == piece) all or (1L shl i) else all }
        return DraughtsBoard(rules, those(mine), those(2 * mine), those(-mine), those(-2 * mine), isMyTurn)
    }

    /** Men go away from the side of their player: the color at the bottom, most likely. */
    fun guess(): Int {
        fun row(color: Int) = squares.indices.filter { squares[it] == color }.let { all -> if (all.isEmpty()) null else all.sumOf { rules.row(it) } / all.size.toFloat() }
        val light = row(1) ?: return if ((row(-1) ?: 0f) > rules.size / 2f) -1 else 1
        val dark = row(-1) ?: return if (light > rules.size / 2f) 1 else -1
        return if (light > dark) 1 else -1
    }
}

object DraughtsDetector {
    /** The board: it looks like a chess board, and may be bigger. */
    fun find(f: Frame, known: ChessGrid? = null): ChessGrid? {
        if (known != null) ChessDetector.find(f, known, known.size)?.let { if (it === known) return it }
        for (rules in DraughtsRules.values()) ChessDetector.find(f, null, rules.size)?.let { if (read(f, it) != null) return it }
        return null
    }

    /** What is on each dark square, or null when this is not draughts: then it must be chess. */
    fun read(f: Frame, g: ChessGrid): DraughtsSight? {
        val rules = DraughtsRules.values().first { it.size == g.size }
        val squares = IntArray(rules.squares)
        val unclear = HashSet<Int>()
        val marks = ArrayList<Int>()
        // Nothing is ever on the light squares.
        var strange = 0
        val lightFloor = floors(f, g, rules, 1)
        for (i in 0 until rules.squares) if (around(f, g, rules.row(i), rules.column(i) xor 1, lightFloor[i], null) != Around.SMOOTH) strange++
        if (strange > 2) return null
        val colors = IntArray(rules.squares)
        val ring = IntArray(3)
        val floor = floors(f, g, rules, 0)
        for (i in 0 until rules.squares) {
            val row = rules.row(i)
            val column = rules.column(i)
            when (around(f, g, row, column, floor[i], ring)) {
                Around.SMOOTH -> Unit
                Around.ROUND -> colors[i] = argb(ring[0], ring[1], ring[2])
                Around.OTHER -> unclear.add(i)
            }
            if (isMarked(f, g, row, column)) marks.add(i)
        }
        if (unclear.size > rules.squares / 3) return null
        val pieces = colors.filter { it != 0 }
        if (pieces.isEmpty()) return null
        val lightest = pieces.maxOf(::light)
        val darkest = pieces.minOf(::light)
        // Cream ones are far lighter than red ones; those of only one color are left at the very end.
        val middle = if (lightest - darkest > 120) (lightest + darkest) / 2 else 330
        for (i in 0 until rules.squares) if (colors[i] != 0) {
            val color = if (light(colors[i]) > middle) 1 else -1
            squares[i] = if (crown(f, g, rules.row(i), rules.column(i), colors[i]) > CROWN) 2 * color else color
        }
        return DraughtsSight(rules, squares, unclear, marks.takeIf { it.size == 2 } ?: emptyList())
    }

    private enum class Around { SMOOTH, ROUND, OTHER }

    /**
     * The color of each square under what is on it: between the pieces, the corners are free.
     * @param side 0 for the dark squares, 1 for the light ones next to them
     */
    private fun floors(f: Frame, g: ChessGrid, rules: DraughtsRules, side: Int): IntArray {
        val all = IntArray(rules.squares) { i ->
            val x = g.left + ((rules.column(i) xor side) + 0.5f) * g.pitch
            val y = g.top + (rules.row(i) + 0.5f) * g.pitch
            var red = 0
            var green = 0
            var blue = 0
            for (k in 0..3) {
                val c = f.at((x + (if (k % 2 == 0) -CORNER else CORNER) * g.pitch).toInt(), (y + (if (k / 2 == 0) -CORNER else CORNER) * g.pitch).toInt())
                red += c.red
                green += c.green
                blue += c.blue
            }
            argb(red / 4, green / 4, blue / 4)
        }
        fun middle(part: (Int) -> Int) = all.map(part).sorted()[all.size / 2]
        val usual = argb(middle { it.red }, middle { it.green }, middle { it.blue })
        // Some of the dark ones have a colored edge.
        if (side == 0) for (i in all.indices) if (gap(all[i], usual) > 50) all[i] = usual
        return all
    }

    /** @param ring gets the color of the piece on this square */
    private fun around(f: Frame, g: ChessGrid, row: Int, column: Int, floor: Int, ring: IntArray?): Around {
        val x = g.left + (column + 0.5f) * g.pitch
        val y = g.top + (row + 0.5f) * g.pitch
        var r = 0
        var gr = 0
        var b = 0
        var covered = 0
        for (k in 0 until SPOTS) {
            val c = f.at((x + RING_X[k] * g.pitch).toInt(), (y + RING_Y[k] * g.pitch).toInt())
            r += c.red
            gr += c.green
            b += c.blue
            // Wood has lighter and darker lines; where a red piece shines, it only differs by being more red.
            if (gap(c, floor) + 100 * abs(redness(c) - redness(floor)) > 75) covered++
        }
        if (covered <= 2) return Around.SMOOTH
        if (covered < SPOTS - 1) return Around.OTHER
        val color = argb(r / SPOTS, gr / SPOTS, b / SPOTS)
        for (k in 0 until SPOTS) {
            val c = f.at((x + RING_X[k] * g.pitch).toInt(), (y + RING_Y[k] * g.pitch).toInt())
            if (gap(c, color) > 190) return Around.OTHER
        }
        if (ring != null) {
            ring[0] = color.red
            ring[1] = color.green
            ring[2] = color.blue
        }
        return Around.ROUND
    }

    /** How much of the middle has another color than the piece. */
    internal fun crown(f: Frame, g: ChessGrid, row: Int, column: Int, color: Int): Float {
        val x = g.left + (column + 0.5f) * g.pitch
        val y = g.top + (row + 0.5f) * g.pitch
        val reach = 0.2f * g.pitch
        var all = 0
        var other = 0
        for (py in (y - reach).toInt()..(y + reach).toInt()) for (px in (x - reach).toInt()..(x + reach).toInt()) {
            val dx = px + 0.5f - x
            val dy = py + 0.5f - y
            if (dx * dx + dy * dy > reach * reach) continue
            all++
            // A crown can be lighter, darker, or only brown on red.
            val c = f.at(px, py)
            if (gap(c, color) > 130 || light(c) < 0.62f * light(color) || abs(redness(c) - redness(color)) > 0.2f) other++
        }
        return other / all.toFloat()
    }

    private fun isMarked(f: Frame, g: ChessGrid, row: Int, column: Int): Boolean {
        val x = g.left + column * g.pitch
        val y = g.top + row * g.pitch
        fun isYellow(px: Float, py: Float) = (-1..1).any { dx -> (-1..1).any { dy ->
            f.at((px + dx).toInt(), (py + dy).toInt()).let { it.red > 215 && it.green in 150..235 && it.blue < 110 && it.red - it.blue > 130 }
        } }
        var n = 0
        for (along in floatArrayOf(0.15f, 0.5f, 0.85f)) {
            if (isYellow(x + along * g.pitch, y + 0.03f * g.pitch)) n++
            if (isYellow(x + along * g.pitch, y + 0.97f * g.pitch)) n++
            if (isYellow(x + 0.03f * g.pitch, y + along * g.pitch)) n++
            if (isYellow(x + 0.97f * g.pitch, y + along * g.pitch)) n++
        }
        return n >= 10
    }

    /** Under the board, it is written in blue that it is my turn. That stays even under a notification. */
    fun isMyTurn(f: Frame, g: ChessGrid): Boolean {
        val y0 = (g.bottom + 110).toInt()
        var blue = 0
        for (y in y0 until minOf(f.height - 40, y0 + 70)) for (x in 110 until 250) {
            val c = f.at(x, y)
            if (c.blue > 170 && c.green in 120..200 && c.red < 110) blue++
        }
        return blue in 60..1500
    }

    private fun redness(c: Int) = c.green / (c.red + 1f)
    private fun light(c: Int) = c.red + c.green + c.blue
    private fun gap(a: Int, b: Int) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    private const val SPOTS = 12
    private const val CORNER = 0.42f
    private val RING_X = FloatArray(SPOTS) { 0.34f * cos(it * Math.PI / 6).toFloat() }
    private val RING_Y = FloatArray(SPOTS) { 0.34f * sin(it * Math.PI / 6).toFloat() }
    private const val CROWN = 0.25f
}
