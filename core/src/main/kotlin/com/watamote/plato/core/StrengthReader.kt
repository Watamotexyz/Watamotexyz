package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reads the strength that the game writes behind the ball while the player aims, such as "69%":
 * in white on a darkened box, in Open Sans SemiBold.
 */
object StrengthReader {
    /**
     * @param sharp pixels of the screen, not reduced
     * @param scale how many of them for one pixel of a [Frame]
     * @param ball its center in [sharp]
     * @param angle direction of the arrow
     */
    fun read(sharp: Frame, scale: Float, ball: Pt, angle: Float): Int? {
        val x = ball.x - DISTANCE * scale * cos(angle)
        val y = ball.y - DISTANCE * scale * sin(angle)
        val left = (x - HALF_WIDTH * scale).toInt().coerceAtLeast(0)
        val top = (y - HALF_HEIGHT * scale).toInt().coerceAtLeast(0)
        val right = (x + HALF_WIDTH * scale).toInt().coerceAtMost(sharp.width)
        val bottom = (y + HALF_HEIGHT * scale).toInt().coerceAtMost(sharp.height)
        if (right - left < 8 || bottom - top < 8) return null
        return Text(sharp, left, top, right - left, bottom - top, scale).number(x - left)
    }

    /** Part of the image, as how white each pixel is compared with the box: 0 to 1. */
    private class Text(sharp: Frame, left: Int, top: Int, val w: Int, val h: Int, scale: Float) {
        private val ink = FloatArray(w * h)
        private val shape = IntArray(w * h)
        /** Height of a digit. */
        private val usual = 8.8f * scale

        private inner class Shape(val id: Int, val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
            val height = y1 - y0
            var digit = -1
        }

        init {
            fun white(i: Int) = sharp.pixels[(top + i / w) * sharp.width + left + i % w].let { minOf(it.red, it.green, it.blue) }
            // The text covers less than half of the box.
            val inBox = (0 until w * h).filter { abs(it % w - w / 2) < 9 * scale && abs(it / w - h / 2) < 6 * scale }
            val ground = inBox.map(::white).sorted()[inBox.size / 2].coerceAtMost(200)
            for (i in ink.indices) ink[i] = ((white(i) - ground) / (255f - ground)).coerceIn(0f, 1f)
        }

        /** @param center where the middle of the text should be */
        fun number(center: Float): Int? {
            val shapes = findShapes()
            for (s in shapes) recognize(s)
            for (last in shapes) {
                if (last.digit < 0 || !isPercent(last)) continue
                var value = last.digit
                var unit = 1
                var digits = 1
                var first = last
                while (true) {
                    val before = shapes.firstOrNull { isJustBefore(it, first) } ?: break
                    if (before.digit < 0 || digits == 3) return null
                    unit *= 10
                    digits++
                    value += before.digit * unit
                    first = before
                }
                if (value > 100 || first.digit == 0 && digits > 1) return null
                // Each digit more moves the last one to the right: is there one that was not seen?
                val expected = center + (0.39f * digits - 0.98f) * last.height
                return value.takeIf { (last.x0 + last.x1) / 2f - expected < 0.27f * last.height }
            }
            return null
        }

        private fun isJustBefore(a: Shape, b: Shape) =
            a.x1 <= b.x0 + 1 && b.x0 - a.x1 < 0.45f * b.height && abs(a.y0 - b.y0) <= 0.12f * b.height && abs(a.y1 - b.y1) <= 0.12f * b.height

        /** White shapes as high as a digit. */
        private fun findShapes(): List<Shape> {
            val found = ArrayList<Shape>()
            val stack = IntArray(w * h)
            var id = 0
            for (start in ink.indices) {
                if (ink[start] < INK || shape[start] != 0) continue
                id++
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
                        if (ink[next] < INK || shape[next] != 0) continue
                        shape[next] = id
                        stack[n++] = next
                    }
                }
                val tall = y1 - y0
                if (tall > 0.7f * usual && tall < 1.5f * usual && x1 - x0 < tall) found.add(Shape(id, x0, y0, x1, y1))
            }
            return found
        }

        private fun recognize(s: Shape) {
            val scores = FloatArray(10) { -1f }
            // The edges are blurred: the shape can be a bit higher than what is really white. The
            // ball can also hide a bit of its side.
            for (aside in intArrayOf(0, -1, 1)) for (above in 0..2) for (below in 0..2) {
                val middle = (s.x0 + s.x1) / 2f + 0.06f * aside * s.height
                val seen = cells(middle, s.y0 - above * 0.5f, s.y1 + below * 0.5f, DIGIT_WIDTH, s)
                for (d in 0..9) scores[d] = maxOf(scores[d], likeness(seen, DIGITS[d]))
                val best = scores.indices.maxByOrNull { scores[it] }!!
                val margin = scores[best] - scores.indices.filter { it != best }.maxOf { scores[it] }
                s.digit = if (scores[best] > 0.8f && margin > 0.04f) best else -1
                if (scores[best] > 0.93f && margin > 0.1f) return
            }
        }

        /** Is there a percent sign right after this digit? */
        private fun isPercent(after: Shape): Boolean {
            val middle = (after.x0 + after.x1) / 2f + 0.98f * after.height
            val reach = (0.15f * after.height).roundToInt()
            return (-reach..reach).any {
                likeness(cells(middle + it, after.y0.toFloat(), after.y1.toFloat(), PERCENT_WIDTH, null), PERCENT) > 0.65f
            }
        }

        /** Averages over [ROWS] rows of squares; [only] this shape and its blurred edge. */
        private fun cells(middle: Float, y0: Float, y1: Float, columns: Int, only: Shape?): FloatArray {
            val size = (y1 - y0) / ROWS
            val x0 = middle - columns * size / 2
            val sum = FloatArray(columns * ROWS)
            for (row in 0 until ROWS) for (column in 0 until columns) {
                var total = 0f
                var weight = 0f
                val fromX = x0 + column * size
                val fromY = y0 + row * size
                for (y in fromY.toInt()..(fromY + size).toInt()) for (x in fromX.toInt()..(fromX + size).toInt()) {
                    val share = (minOf(x + 1f, fromX + size) - maxOf(x.toFloat(), fromX)) * (minOf(y + 1f, fromY + size) - maxOf(y.toFloat(), fromY))
                    if (share <= 0f) continue
                    weight += share
                    if (x in 0 until w && y in 0 until h && (only == null || touches(x, y, only.id))) total += share * ink[y * w + x]
                }
                sum[row * columns + column] = if (weight > 0f) total / weight else 0f
            }
            return sum
        }

        private fun touches(x: Int, y: Int, id: Int): Boolean {
            for (dy in -1..1) for (dx in -1..1) {
                if (x + dx in 0 until w && y + dy in 0 until h && shape[(y + dy) * w + x + dx] == id) return true
            }
            return false
        }
    }

    /** 1 for the same picture, 0 for unrelated ones. */
    private fun likeness(a: FloatArray, b: FloatArray): Float {
        val meanA = a.average().toFloat()
        val meanB = b.average().toFloat()
        var ab = 0f
        var aa = 1e-6f
        var bb = 1e-6f
        for (i in a.indices) {
            val x = a[i] - meanA
            val y = b[i] - meanB
            ab += x * y
            aa += x * x
            bb += y * y
        }
        return ab / sqrt(aa * bb)
    }

    /** From the ball to the middle of the text, in pixels of a [Frame]. */
    private const val DISTANCE = 18f
    private const val HALF_WIDTH = 22f
    private const val HALF_HEIGHT = 13f
    private const val INK = 0.62f

    private const val ROWS = 14
    private const val DIGIT_WIDTH = 10
    private const val PERCENT_WIDTH = 16

    /** How dark each square is, from 0 (written as a dot) to f, row by row. */
    private fun picture(cells: String) = FloatArray(cells.length) { if (cells[it] == '.') 0f else cells[it].digitToInt(16) / 15f }

    private val DIGITS = arrayOf(
        "..4cffb4...5ffddff4..df8..8fc.3fe1..1ef36fc....cf68fa....af89f9....9f9" +
            "9f9....9f98fa....af86fc....cf63fe1..1ef3.cf8..8fd..4ffddff5...4bffc4..",
        ".....7ff.....1bfff....3dfcff....cf84ff....25.4ff.......4ff.......4ff.." +
            ".....4ff.......4ff.......4ff.......4ff.......4ff.......4ff.......4ff..",
        ".28dffc5..4effeeff7.2d92..9fe..1....2ff2......2ff1......7fc......2ef4." +
            "....1df9.....1dfa.....1cfa.....1cf9.....1cf8......9ffeeeeee9affffffff9",
        ".4adfec6..5ffedeff8..a5...7ff1......1ff2......3fe...1125df5...8fffd3.." +
            "..5aadfe7.......4ff4.......bf8.......cf854....7ff39fedceff9.3adffeb5..",
        ".....4ff2......dff2.....8fef2....3f9df2....de1ef2...8f5.ef2..3fa..ef2." +
            ".de1..ef2.8f6...ef2.ffeeeeffeeeeeeeeffee......ef2.......ef2.......ef2.",
        ".affffff8..cffeeee7..df4.......ef2.......ff1......1ffbcca4..2fffffff7." +
            ".22..3bff2......1ef6.......cf7.......ef5451..19fe17ffddfff5.3adffda3..",
        "...3adff9...8ffecc9..5fe5......df4......3fd.......7f94bed81.9fbfdcffc." +
            "9ff6..3ef59fb....9f98fa....8f95fd....af8.df8..4ff3.4ffddff9...3aefc7..",
        "cffffffffdceeeeeeffc.......df6......5fe1......bf8......3ff2......afa.." +
            "....2ff3......8fb......1ef5......7fd......1ef7......6fe1......df9.....",
        "..7cffc6...9ffccff9.2ff3..4ff13fe....ef2.ef4..4fd..5ff88fe4...5fffe3.." +
            ".4efbefd3.2ef5.18fe28f9....af79f7....8f97fc1..1df61dfebbefc..18dffd71.",
        "..6cfeb3...9ffdeff4.3ff4..8fd.8fa....df59f8....af89f9....bf95fe3..6ff9" +
            ".cffdefbf9.18cdb49f7.......df3......4fd......5ef5..9cceff8...9ffda3..."
    ).map(::picture)
    private val PERCENT = picture(
        ".3dfc4....4c5...1ee9ee1...dd1...4f8.7f5..6f6....7f6.5f8.1ec.....7f5.4f8.8f4.....6f6.6f72fb1685..2fb.af49f3cfff9." +
            ".afffb3f94fa1cf2..686.be18f5.7f5.....5f7.9f4.6f6.....de1.8f4.6f6....6f6..6f7.9f4...1ec...1ee9ed....6c4....4dfc3."
    )
}
