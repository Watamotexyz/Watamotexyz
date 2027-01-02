package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A shot of Bubble Bay.
 * @param angle in radians, 0 to the right and PI / 2 straight up
 * @param path where the bubble turns, in the lengths of [BayShape], from the launcher to the [cell]
 * @param popped how many bubbles burst, the one that was shot included
 * @param dropped how many fall because nothing holds them any more
 */
class BayShot(val cell: Int, val angle: Float, val path: List<Pt>, val popped: Int, val dropped: Int, val value: Float) {
    val bounces get() = path.size - 2
}

/** Bubbles of one player, and what happens to them. */
class BayField(val shape: BayShape, val cells: ByteArray) {
    var popped = 0
        private set
    var dropped = 0
        private set

    fun copy() = BayField(shape, cells.copyOf())

    /** Puts a bubble there. [popped] and [dropped] tell what that did. */
    fun put(cell: Int, color: Int) {
        val stack = Buffer.ints(2 * shape.cells)
        cells[cell] = color.toByte()
        popped = 0
        dropped = 0
        var size = 0
        stack[size++] = cell
        // Negative: it is known already.
        cells[cell] = (-color).toByte()
        var at = 0
        while (at < size) for (n in shape.around[stack[at++]]) if (cells[n].toInt() == color) {
            cells[n] = (-color).toByte()
            stack[size++] = n
        }
        val bursts = size >= 3
        for (i in 0 until size) cells[stack[i]] = if (bursts) 0 else color.toByte()
        if (!bursts) return
        popped = size
        dropped = drop(stack)
    }

    /** Whether nothing would fall. */
    fun isHeld() = copy().drop(IntArray(2 * shape.cells)) == 0

    /** Takes away what does not hold on the first row. */
    private fun drop(stack: IntArray): Int {
        var size = 0
        for (c in 0 until shape.count(0)) if (cells[c] > 0) {
            cells[c] = (-cells[c]).toByte()
            stack[size++] = c
        }
        var at = 0
        while (at < size) for (n in shape.around[stack[at++]]) if (cells[n] > 0) {
            cells[n] = (-cells[n]).toByte()
            stack[size++] = n
        }
        var fallen = 0
        for (i in cells.indices) {
            if (cells[i] > 0) fallen++
            cells[i] = if (cells[i] < 0) (-cells[i]).toByte() else 0
        }
        return fallen
    }
}

/** Where a shot goes. */
internal class BayShooter(private val shape: BayShape, private val from: Pt) {
    private val xs = FloatArray(shape.cells) { shape.x(it) }
    private val ys = FloatArray(shape.cells) { shape.y(it) }
    /** Bubbles that a shot can touch: something next to them is empty. */
    private val open = IntArray(shape.cells)
    private var opened = 0

    fun aimAt(cells: ByteArray) {
        opened = 0
        for (i in cells.indices) {
            if (cells[i] <= 0) continue
            if (shape.row(i) == shape.rows - 1 || shape.around[i].any { cells[it].toInt() == 0 }) open[opened++] = i
        }
    }

    /**
     * @param reach how close to the middle of another bubble this one stops
     * @param path gets the points where it turns, and where it stops
     * @return the cell where it ends, or -1
     */
    fun shoot(cells: ByteArray, angle: Float, reach: Float, path: MutableList<Pt>? = null): Int {
        var x = from.x
        var y = from.y
        var dx = cos(angle)
        val dy = -sin(angle)
        path?.add(from)
        repeat(MOST_BOUNCES) {
            val wall = if (dx > 0) (shape.columns - 0.5f - x) / dx else if (dx < 0) (0.5f - x) / dx else Float.MAX_VALUE
            val ceiling = -y / dy
            var first = minOf(wall, ceiling)
            var touches = false
            for (i in 0 until opened) {
                val bx = xs[open[i]] - x
                val by = ys[open[i]] - y
                val along = bx * dx + by * dy
                if (along <= 0) continue
                val depth = reach * reach - (bx * bx + by * by - along * along)
                if (depth <= 0) continue
                val at = along - sqrt(depth)
                if (at < first) {
                    first = maxOf(0f, at)
                    touches = true
                }
            }
            x += first * dx
            y += first * dy
            if (touches || ceiling <= wall) return nearest(cells, x, y).also { if (it >= 0) path?.add(Pt(xs[it], ys[it])) }
            path?.add(Pt(x, y))
            dx = -dx
        }
        return -1
    }

    private fun nearest(cells: ByteArray, x: Float, y: Float): Int {
        val middle = (y / Bay.ROW + 0.5f).toInt()
        var best = -1
        var least = 4f
        for (row in middle - 1..middle + 1) {
            if (row !in 0 until shape.rows) continue
            val column = (x - if (shape.isWide(row)) 0f else 0.5f).toInt()
            for (c in column - 1..column + 1) {
                if (c !in 0 until shape.count(row)) continue
                val i = shape.cell(row, c)
                if (cells[i].toInt() != 0) continue
                val far = (xs[i] - x) * (xs[i] - x) + (ys[i] - y) * (ys[i] - y)
                if (far < least) {
                    least = far
                    best = i
                }
            }
        }
        // Further down than the last row, the game is lost.
        return if (least > 1.2f) -1 else best
    }

    private companion object {
        const val MOST_BOUNCES = 7
    }
}

/** What matters in a game of Bubble Bay. */
class BayTaste(
    /** For a shot that bursts something, for each bubble more than three, and for each one that falls. */
    val burst: Float = 2f, val more: Float = 1f, val fall: Float = 1.2f,
    /** For each bubble that is left, and for how low it hangs: from 0 in the first row to 1 above the line. */
    val each: Float = 1f, val low: Float = 2f,
    /** For the lowest one, when it comes close to the line. */
    val danger: Float = 30f,
    /** For each color that can burst something at once. */
    val ready: Float = 1f
)

/**
 * Finds the best shot: this bubble, the next one, and each color that can come after that.
 * @param hand how exactly a finger aims: the usual error, in degrees
 */
class BaySolver(private val taste: BayTaste = BayTaste(), private val breadth: Int = 8, private val isAlone: Boolean = false, hand: Float = 0.5f) {
    /** How likely it is to shoot that many steps too far to one side. */
    private val errors = (-SLIPS..SLIPS).map { exp(-0.5f * (it * STEP / (hand * PI.toFloat() / 180)).let { e -> e * e }) }.let { all -> FloatArray(all.size) { all[it] / all.sum() } }

    /**
     * @param from where the bubble leaves, in the lengths of [shape]
     * @param next the color that comes after this one, or [Bay.NONE] when it is not known
     * @return the possible shots, the best one first
     */
    fun advise(shape: BayShape, cells: List<Int>, from: Pt, color: Int, next: Int): List<BayShot> {
        val field = BayField(shape, ByteArray(shape.cells) { cells[it].toByte() })
        val shooter = BayShooter(shape, from).apply { aimAt(field.cells) }
        // How big the bubbles are for the game is not known exactly: both have to agree, if possible.
        val narrow = IntArray(FINE) { shooter.shoot(field.cells, angle(it, FINE), NARROW) }
        val wide = IntArray(FINE) { shooter.shoot(field.cells, angle(it, FINE), WIDE) }
        var ends = IntArray(FINE) { if (narrow[it] == wide[it]) narrow[it] else -1 }
        if (ends.all { it < 0 }) ends = IntArray(FINE) { shooter.shoot(field.cells, angle(it, FINE), USUAL) }

        // Colors that are not there any more do not come either.
        val colors = (cells.toSet() + color + next - Bay.NONE).toIntArray()
        val reached = (narrow + wide + ends).filter { it >= 0 }.distinct()
        fun weigh(i: Int): Float {
            val after = field.copy().apply { put(reached[i], color) }
            return gain(after) + follow(after, from, next, colors)
        }
        val worths = if (isAlone) reached.indices.map(::weigh) else Parallel.map(reached.size, ::weigh)
        val worth = FloatArray(shape.cells + 1) { LOST }
        for ((i, cell) in reached.withIndex()) worth[cell] = worths[i]
        fun worthOf(cell: Int) = worth[if (cell < 0) shape.cells else cell]
        // A finger is not exact: what is on both sides counts too.
        val hoped = FloatArray(FINE) { i ->
            var sum = 0f
            for ((k, share) in errors.withIndex()) {
                val at = (i + k - SLIPS).coerceIn(0, FINE - 1)
                sum += share * (worthOf(narrow[at]) + worthOf(wide[at])) / 2
            }
            sum
        }

        val best = HashMap<Int, BayShot>()
        var start = 0
        while (start < FINE) {
            var end = start
            while (end + 1 < FINE && ends[end + 1] == ends[start]) end++
            val cell = ends[start]
            if (cell >= 0) {
                // In the middle, unless one side is much better than the other.
                val at = (start..end).maxBy { hoped[it] + 0.01f * minOf(it - start, end - it) }
                val path = ArrayList<Pt>()
                shooter.shoot(field.cells, angle(at, FINE), USUAL, path)
                val value = hoped[at] - BOUNCE * (path.size - 2)
                if (value > (best[cell]?.value ?: Float.NEGATIVE_INFINITY)) {
                    val after = field.copy().apply { put(cell, color) }
                    best[cell] = BayShot(cell, angle(at, FINE), path, after.popped, after.dropped, value)
                }
            }
            start = end + 1
        }
        return best.values.sortedByDescending { it.value }
    }

    private fun gain(f: BayField) = if (f.popped == 0) 0f else taste.burst + taste.more * (f.popped - 3) + taste.fall * f.dropped

    /** The best that can come after that. */
    private fun follow(field: BayField, from: Pt, next: Int, colors: IntArray): Float {
        val cells = ends(field, from)
        if (next == Bay.NONE) return chance(field, cells, colors)
        if (cells.isEmpty()) return LOST
        val after = cells.map { cell -> field.copy().apply { put(cell, next) } }
        return after.map { it to gain(it) + worth(it) }.sortedByDescending { it.second }.take(breadth).maxOf { (f, _) ->
            gain(f) + chance(f, ends(f, from), colors)
        }
    }

    /** When any color can come: the best place for each of them. */
    private fun chance(field: BayField, cells: IntArray, colors: IntArray): Float {
        if (cells.isEmpty()) return LOST
        val keep = field.cells
        val trial = BayField(field.shape, ByteArray(keep.size))
        var sum = 0f
        for (color in colors) {
            var best = LOST
            var bursts = false
            for (cell in cells) {
                System.arraycopy(keep, 0, trial.cells, 0, keep.size)
                trial.put(cell, color)
                if (trial.popped > 0) bursts = true
                best = maxOf(best, gain(trial) + worth(trial))
            }
            sum += best + if (bursts) taste.ready else 0f
        }
        return sum / colors.size
    }

    /** Where a bubble can end, without looking at how exact the shot has to be. */
    private fun ends(field: BayField, from: Pt): IntArray {
        val shooter = BayShooter(field.shape, from).apply { aimAt(field.cells) }
        val seen = BooleanArray(field.cells.size)
        for (i in 0 until COARSE) shooter.shoot(field.cells, angle(i, COARSE), USUAL).let { if (it >= 0) seen[it] = true }
        return seen.indices.filter { seen[it] }.toIntArray()
    }

    /** How good it is to have these bubbles left, without doing anything. */
    private fun worth(f: BayField): Float {
        var sum = 0f
        var lowest = 0
        val rows = f.shape.rows
        for (i in f.cells.indices) if (f.cells[i] > 0) {
            val row = f.shape.row(i)
            sum += taste.each + taste.low * row / rows
            lowest = row
        }
        val share = (lowest + 1f) / rows
        return -sum - taste.danger * share * share * share * share
    }

    private fun angle(i: Int, count: Int) = FLATTEST + (STEEPEST - FLATTEST) * (i + 0.5f) / count

    companion object {
        /** Whether this shot still does the same on another board. */
        fun check(shape: BayShape, cells: List<Int>, from: Pt, color: Int, shot: BayShot): Boolean {
            val field = BayField(shape, ByteArray(shape.cells) { cells[it].toByte() })
            val shooter = BayShooter(shape, from).apply { aimAt(field.cells) }
            if (shooter.shoot(field.cells, shot.angle, USUAL) != shot.cell) return false
            field.put(shot.cell, color)
            return field.popped >= shot.popped && field.dropped >= shot.dropped
        }

        private const val FLATTEST = (14 * PI / 180).toFloat()
        private const val STEEPEST = (166 * PI / 180).toFloat()
        private const val FINE = 608
        private const val STEP = (STEEPEST - FLATTEST) / FINE
        private const val COARSE = 152
        /** Errors are looked at up to that many steps. */
        private const val SLIPS = 5
        /** It takes time to aim at a wall. */
        private const val BOUNCE = 0.15f
        internal const val USUAL = 0.88f
        private const val NARROW = 0.82f
        private const val WIDE = 0.94f
        private const val LOST = -1000f
    }
}
