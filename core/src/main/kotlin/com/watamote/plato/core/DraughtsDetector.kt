package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * @param squares for each dark square, numbered like in [DraughtsRules]: 1 and 2 for a light man and a light
 * king, -1 and -2 for dark ones, 0 for nothing
 * @param unclear squares that something passes over, or that our own drawing hides
 * @param marks those with a yellow edge: where the last piece came from and went to
 * @param doubtful pieces that may be a man or a king
 * @param framed squares where our own drawing hides the edges: they may be yellow too
 */
class DraughtsSight(
    val rules: DraughtsRules, val squares: IntArray, val unclear: Set<Int>, val marks: List<Int>, val doubtful: Set<Int> = emptySet(),
    val framed: Set<Int> = emptySet()
) {
    /** One bit for each square with a light piece, with a dark one, and for the others that cannot be told. */
    internal val light = bits { squares[it] > 0 }
    internal val dark = bits { squares[it] < 0 }
    internal val hidden = bits { it in unclear }
    /** Those that are kings or men for sure. */
    internal val kings = bits { abs(squares[it]) == 2 && it !in doubtful }
    internal val men = bits { abs(squares[it]) == 1 && it !in doubtful }

    private inline fun bits(isIn: (Int) -> Boolean): Long {
        var all = 0L
        for (i in squares.indices) if (isIn(i)) all = all or (1L shl i)
        return all
    }

    /** Whether the pieces are at the same places: what kind they are can be harder to see from one time to the next. */
    fun isLike(o: DraughtsSight?) = o != null && rules == o.rules && light == o.light && dark == o.dark && hidden == o.hidden

    /** The color at the bottom when a game starts, 1 for the light one, or 0. */
    val starts: Int get() {
        if (hidden != 0L) return 0
        val top = (1L shl rules.men) - 1
        val bottom = top shl rules.squares - rules.men
        return if (light == bottom && dark == top) 1 else if (light == top && dark == bottom) -1 else 0
    }

    /** @param mine my color */
    fun board(mine: Int, isMyTurn: Boolean): DraughtsBoard {
        val all = if (mine > 0) light else dark
        val others = if (mine > 0) dark else light
        // Whatever is at the end of its way is a king, and only a king can look like one for sure.
        val crowned = kings or (all and men.inv() and rules.top) or (others and men.inv() and rules.bottom)
        return DraughtsBoard(rules, all and crowned.inv(), all and crowned, others and crowned.inv(), others and crowned, isMyTurn)
    }

    /** My color: that of the men who go away from the bottom. */
    fun guess(isMyTurn: Boolean): Int {
        // At my turn, the last one who moved is the other one.
        val mover = marks.singleOrNull { squares[it] != 0 && it !in unclear }
        if (isMyTurn && marks.size == 2 && mover != null) return if (squares[mover] > 0) -1 else 1
        fun row(color: Int) = squares.indices.filter { squares[it] * color > 0 }.let { all -> if (all.isEmpty()) null else all.sumOf { rules.row(it) } / all.size.toFloat() }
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

    /**
     * What is on each dark square, or null when this is not draughts: then it must be chess.
     * @param covers what our own drawing hides
     */
    fun read(f: Frame, g: ChessGrid, covers: List<BoardCover> = emptyList()): DraughtsSight? {
        val rules = DraughtsRules.values().first { it.size == g.size }
        val squares = IntArray(rules.squares)
        val unclear = HashSet<Int>()
        val marks = ArrayList<Int>()
        // Nothing is ever on the light squares.
        var strange = 0
        val lightFloor = floors(f, g, rules, 1, covers)
        for (i in 0 until rules.squares) {
            val row = rules.row(i)
            val column = rules.column(i) xor 1
            if (around(f, g, row, column, lightFloor[i], null, covers) != Around.SMOOTH && over(g, row, column, covers) == null) strange++
        }
        if (strange > 2) return null
        val colors = IntArray(rules.squares)
        val ring = IntArray(3)
        val floor = floors(f, g, rules, 0, covers)
        for (i in 0 until rules.squares) {
            val row = rules.row(i)
            val column = rules.column(i)
            when (around(f, g, row, column, floor[i], ring, covers)) {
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
        val doubtful = HashSet<Int>()
        for (i in 0 until rules.squares) if (colors[i] != 0) {
            val color = if (light(colors[i]) > middle) 1 else -1
            val isKing = isKing(f, g, rules.row(i), rules.column(i), covers)
            squares[i] = if (isKing == true) 2 * color else color
            if (isKing == null) doubtful.add(i)
        }
        // Nobody has so many kings: these men look like that.
        for (color in intArrayOf(1, -1)) {
            val all = squares.indices.filter { squares[it] * color > 0 }
            val kings = all.filter { squares[it] == 2 * color && it !in doubtful }
            if (kings.size < MANY || 2 * kings.size < all.size) continue
            doubtful.addAll(all)
            for (i in kings) squares[i] = color
        }
        val framed = covers.flatMapTo(HashSet()) { cover -> listOf(cover.way.first(), cover.way.last()).map { rules.square(it / g.size, it % g.size) } }
        val isRight = marks.size == 2 || marks.size == 1 && (framed.isNotEmpty() || unclear.isNotEmpty())
        return DraughtsSight(rules, squares, unclear, if (isRight) marks else emptyList(), doubtful, framed)
    }

    private enum class Around { SMOOTH, ROUND, OTHER }

    /**
     * The color of each square under what is on it: between the pieces, the corners are free.
     * @param side 0 for the dark squares, 1 for the light ones next to them
     */
    private fun floors(f: Frame, g: ChessGrid, rules: DraughtsRules, side: Int, covers: List<BoardCover>): IntArray {
        val all = IntArray(rules.squares) { i ->
            val row = rules.row(i)
            val column = rules.column(i) xor side
            val over = over(g, row, column, covers)
            var red = 0
            var green = 0
            var blue = 0
            var n = 0
            for (k in 0..3) {
                val x = 0.5f + if (k % 2 == 0) -CORNER else CORNER
                val y = 0.5f + if (k / 2 == 0) -CORNER else CORNER
                if (over != null && isHidden(over, g, row, column, x, y)) continue
                val c = f.at((g.left + (column + x) * g.pitch).toInt(), (g.top + (row + y) * g.pitch).toInt())
                red += c.red
                green += c.green
                blue += c.blue
                n++
            }
            if (n == 0) 0 else argb(red / n, green / n, blue / n)
        }
        val seen = all.filter { it != 0 }
        fun middle(part: (Int) -> Int) = seen.map(part).sorted()[seen.size / 2]
        val usual = argb(middle { it.red }, middle { it.green }, middle { it.blue })
        // Some of the dark ones have a colored edge.
        for (i in all.indices) if (all[i] == 0 || side == 0 && gap(all[i], usual) > 50) all[i] = usual
        return all
    }

    /** Those of our drawings that are on this square, or null. */
    private fun over(g: ChessGrid, row: Int, column: Int, covers: List<BoardCover>): List<BoardCover>? =
        if (covers.isEmpty()) null else covers.filter { row * g.size + column in it.squares }.takeIf { it.isNotEmpty() }

    /** Whether our drawing is at this point of a square, or right beside it: pixels are mixed there. */
    private fun isHidden(over: List<BoardCover>, g: ChessGrid, row: Int, column: Int, x: Float, y: Float): Boolean {
        val square = row * g.size + column
        for (cover in over) for (dy in -1..1) for (dx in -1..1) if (cover.at(square, x + dx * BESIDE, y + dy * BESIDE) != BoardCover.By.NOTHING) return true
        return false
    }

    /** @param ring gets the color of the piece on this square */
    private fun around(f: Frame, g: ChessGrid, row: Int, column: Int, floor: Int, ring: IntArray?, covers: List<BoardCover>): Around {
        val x = g.left + (column + 0.5f) * g.pitch
        val y = g.top + (row + 0.5f) * g.pitch
        val over = over(g, row, column, covers)
        var r = 0
        var gr = 0
        var b = 0
        var covered = 0
        var n = 0
        // One bit for each of them that our drawing hides.
        var without = 0
        for (k in 0 until SPOTS) {
            if (over != null && isHidden(over, g, row, column, 0.5f + RING_X[k], 0.5f + RING_Y[k])) {
                without = without or (1 shl k)
                continue
            }
            n++
            val c = f.at((x + RING_X[k] * g.pitch).toInt(), (y + RING_Y[k] * g.pitch).toInt())
            r += c.red
            gr += c.green
            b += c.blue
            // Wood has lighter and darker lines; where a red piece shines, it only differs by being more red.
            if (gap(c, floor) + 100 * abs(redness(c) - redness(floor)) > 75) covered++
        }
        if (n < FEW) return Around.OTHER
        if (covered <= n / 6) return Around.SMOOTH
        if (covered < n - 1) return Around.OTHER
        val color = argb(r / n, gr / n, b / n)
        for (k in 0 until SPOTS) {
            if (without ushr k and 1 != 0) continue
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

    /**
     * Whether a piece has a crown: a wide band below its middle and a ball near its top, in another color.
     * Null when that is hard to tell.
     */
    internal fun isKing(f: Frame, g: ChessGrid, row: Int, column: Int, covers: List<BoardCover> = emptyList()): Boolean? {
        val over = over(g, row, column, covers)
        fun isFree(all: FloatArray, y: Float) = over == null || all.none { isHidden(over, g, row, column, it, y) }
        fun color(all: FloatArray, y: Float): Int {
            val sums = FloatArray(3)
            for (x in all) f.blend(g.left + (column + x) * g.pitch, g.top + (row + y) * g.pitch, sums, 0)
            return argb((sums[0] / all.size).toInt(), (sums[1] / all.size).toInt(), (sums[2] / all.size).toInt())
        }
        // Each line of the band has to be there.
        var band = Int.MAX_VALUE
        for (y in BAND_Y) {
            if (!isFree(BAND, y) || !isFree(BESIDE_BAND, y)) return null
            band = minOf(band, gap(color(BAND, y), color(BESIDE_BAND, y)))
        }
        if (!isFree(BALL, BALL_Y) || !isFree(BESIDE_BALL, BALL_Y)) return null
        val ball = gap(color(BALL, BALL_Y), color(BESIDE_BALL, BALL_Y))
        return if (band > 110 && ball > 110) true else if (band < 90 && ball < 100) false else null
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

    /** Under the board, it is written in blue that it is my turn: see [ChessDetector.isMyTurn]. */
    fun isMyTurn(f: Frame, g: ChessGrid, end: Int = f.height - 40): Boolean {
        val y0 = (g.bottom + 110).toInt()
        var blue = 0
        for (y in y0 until minOf(end, y0 + 70)) for (x in 110 until 250) {
            val c = f.at(x, y)
            if (c.blue > 170 && c.green in 120..200 && c.red < 110) blue++
        }
        return blue in 60..1500
    }

    private fun redness(c: Int) = c.green / (c.red + 1f)
    private fun light(c: Int) = c.red + c.green + c.blue
    private fun gap(a: Int, b: Int) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    private const val SPOTS = 12
    /** Fewer of them do not tell anything. */
    private const val FEW = 6
    private const val CORNER = 0.37f
    private const val BESIDE = 0.03f
    private val RING_X = FloatArray(SPOTS) { 0.34f * cos(it * Math.PI / 6).toFloat() }
    private val RING_Y = FloatArray(SPOTS) { 0.34f * sin(it * Math.PI / 6).toFloat() }
    // Where the parts of a crown are, and what is beside them.
    private val BAND = floatArrayOf(0.38f, 0.44f, 0.5f, 0.56f, 0.62f)
    private val BESIDE_BAND = floatArrayOf(0.245f, 0.755f)
    private val BAND_Y = floatArrayOf(0.555f, 0.58f, 0.605f)
    private val BALL = floatArrayOf(0.48f, 0.5f, 0.52f)
    private val BESIDE_BALL = floatArrayOf(0.395f, 0.605f)
    private const val BALL_Y = 0.3f
    /** More kings than that are not likely. */
    private const val MANY = 5
}
