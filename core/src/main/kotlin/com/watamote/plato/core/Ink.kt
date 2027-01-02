package com.watamote.plato.core

import kotlin.math.sqrt

/**
 * A part of an image where something is written.
 * @param ink how much of each pixel is covered by the letters: 0 to 1
 */
internal class Ink(val w: Int, val h: Int, private val ink: FloatArray) {
    /** Pixels that touch each other: most often a letter. */
    class Shape(val id: Int, val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
        val width get() = x1 - x0
        val height get() = y1 - y0
        /** Which character it is, or -1. */
        var character = -1
    }

    private val shape = IntArray(w * h)
    val shapes: List<Shape> = findShapes()

    private fun findShapes(): List<Shape> {
        val found = ArrayList<Shape>()
        val stack = Buffer.ints(w * h)
        for (start in ink.indices) {
            if (ink[start] < ENOUGH || shape[start] != 0) continue
            val id = found.size + 1
            var n = 0
            stack[n++] = start
            shape[start] = id
            var x0 = w
            var y0 = h
            var x1 = 0
            var y1 = 0
            while (n > 0) {
                val i = stack[--n]
                val x = i % w
                val y = i / w
                x0 = minOf(x0, x)
                y0 = minOf(y0, y)
                x1 = maxOf(x1, x + 1)
                y1 = maxOf(y1, y + 1)
                for (dy in -1..1) for (dx in -1..1) {
                    if (x + dx !in 0 until w || y + dy !in 0 until h) continue
                    val next = i + dy * w + dx
                    if (ink[next] < ENOUGH || shape[next] != 0) continue
                    shape[next] = id
                    stack[n++] = next
                }
            }
            found.add(Shape(id, x0, y0, x1, y1))
        }
        return found
    }

    /** Finds which of these characters a shape is. */
    fun recognize(s: Shape, characters: List<FloatArray>) {
        val scores = FloatArray(characters.size) { -1f }
        // The edges are blurred: the shape can be a bit higher than what is really covered. Something
        // can also hide a bit of its side.
        for (aside in SIDES) {
            for (above in 0..2) for (below in 0..2) {
                val middle = (s.x0 + s.x1) / 2f + 0.06f * aside * s.height
                val seen = cells(middle, s.y0 - above * 0.5f, s.y1 + below * 0.5f, DIGIT_WIDTH, s)
                for (d in scores.indices) scores[d] = maxOf(scores[d], likeness(seen, characters[d]))
                var best = 0
                for (d in scores.indices) if (scores[d] > scores[best]) best = d
                var second = -1f
                for (d in scores.indices) if (d != best && scores[d] > second) second = scores[d]
                val margin = scores[best] - second
                s.character = if (scores[best] > 0.8f && margin > 0.04f) best else -1
                if (scores[best] > 0.93f && margin > 0.1f) return
            }
            // A letter, or something else.
            if (scores.max() < 0.6f) return
        }
    }

    /** Averages over [ROWS] rows of squares, [normalized]; [only] this shape and its blurred edge. */
    fun cells(middle: Float, y0: Float, y1: Float, columns: Int, only: Shape?): FloatArray {
        val size = (y1 - y0) / ROWS
        val view = if (only == null) all else alone?.takeIf { it.of === only } ?: viewOf(only).also { alone = it }
        val across = Shares(middle - columns * size / 2, size, columns)
        val down = Shares(y0, size, ROWS)
        val sum = FloatArray(columns * ROWS)
        for (row in 0 until ROWS) for (column in 0 until columns) {
            var total = 0f
            var weight = 0f
            for (j in 0 until down.count(row)) {
                val high = down.share(row, j)
                val y = down.first[row] + j - view.y0
                for (i in 0 until across.count(column)) {
                    val share = across.share(column, i) * high
                    if (share <= 0f) continue
                    weight += share
                    val x = across.first[column] + i - view.x0
                    if (x >= 0 && y >= 0 && x < view.w && y < view.h) total += share * view.ink[y * view.w + x]
                }
            }
            sum[row * columns + column] = if (weight > 0f) total / weight else 0f
        }
        return normalized(sum)
    }

    /** What is written in a part of the image, or only the shape it is [of]. */
    private class View(val of: Shape?, val x0: Int, val y0: Int, val w: Int, val h: Int, val ink: FloatArray)

    private val all = View(null, 0, 0, w, h, ink)
    /** The last one. */
    private var alone: View? = null

    /** A shape with the pixels that touch it. */
    private fun viewOf(s: Shape): View {
        val x0 = maxOf(0, s.x0 - 1)
        val y0 = maxOf(0, s.y0 - 1)
        val x1 = minOf(w, s.x1 + 1)
        val y1 = minOf(h, s.y1 + 1)
        val own = FloatArray((x1 - x0) * (y1 - y0))
        for (y in s.y0 until s.y1) for (x in s.x0 until s.x1) {
            if (shape[y * w + x] != s.id) continue
            for (ny in maxOf(y0, y - 1)..minOf(y1 - 1, y + 1)) for (nx in maxOf(x0, x - 1)..minOf(x1 - 1, x + 1)) {
                own[(ny - y0) * (x1 - x0) + nx - x0] = ink[ny * w + nx]
            }
        }
        return View(s, x0, y0, x1 - x0, y1 - y0, own)
    }

    /** Which pixels each of [n] parts in a row covers, and how much of them. */
    private class Shares(start: Float, size: Float, n: Int) {
        private val room = size.toInt() + 3
        val first = IntArray(n)
        private val counts = IntArray(n)
        private val shares = FloatArray(n * room)

        init {
            for (k in 0 until n) {
                val from = start + k * size
                first[k] = from.toInt()
                counts[k] = (from + size).toInt() - first[k] + 1
                for (i in 0 until counts[k]) {
                    val at = first[k] + i
                    shares[k * room + i] = minOf(at + 1f, from + size) - maxOf(at.toFloat(), from)
                }
            }
        }

        fun count(k: Int) = counts[k]
        fun share(k: Int, i: Int) = shares[k * room + i]
    }

    /** Whether it is a thin line that leans to the right. */
    fun isSlash(s: Shape): Boolean {
        fun middle(y: Int): Float? {
            val row = (s.x0 until s.x1).filter { shape[y * w + it] == s.id }
            return if (row.isEmpty() || row.last() - row.first() > 0.42f * s.height) null else (row.first() + row.last()) / 2f
        }
        val rows = (1..5).map { middle(s.y0 + s.height * it / 6) ?: return false }
        return rows.zipWithNext().all { (a, b) -> a - b > 0.02f * s.height } && rows.first() - rows.last() > 0.18f * s.height
    }

    companion object {
        const val ROWS = 14
        private const val DIGIT_WIDTH = 10
        private const val ENOUGH = 0.62f

        private val SIDES = intArrayOf(0, -1, 1)

        /** Moves and scales the values, to compare pictures whatever their contrast is. */
        fun normalized(a: FloatArray): FloatArray {
            var mean = 0f
            for (x in a) mean += x / a.size
            var length = 1e-6f
            for (x in a) length += (x - mean) * (x - mean)
            val scale = 1 / sqrt(length)
            for (i in a.indices) a[i] = (a[i] - mean) * scale
            return a
        }

        /** 1 for the same picture, 0 for unrelated ones; both are [normalized]. */
        fun likeness(a: FloatArray, b: FloatArray): Float {
            var sum = 0f
            for (i in a.indices) sum += a[i] * b[i]
            return sum
        }
    }
}
