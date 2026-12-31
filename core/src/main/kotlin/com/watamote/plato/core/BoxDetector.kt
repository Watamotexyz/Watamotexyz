package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where a dots and boxes board is on screen.
 * @param columns boxes, not dots
 * @param left of the first dot, like [top]
 * @param pitch distance between two dots
 */
class BoxGrid(val columns: Int, val rows: Int, val left: Float, val top: Float, val pitch: Float) {
    val layout = BoxLayout(columns, rows)
    val bottom get() = top + rows * pitch

    fun dot(column: Int, row: Int) = Pt(left + column * pitch, top + row * pitch)

    /** The two dots that a line of [layout] joins. */
    fun ends(line: Int): Pair<Pt, Pt> {
        val c = layout.column(line)
        val r = layout.row(line)
        return dot(c, r) to if (layout.isHorizontal(line)) dot(c + 1, r) else dot(c, r + 1)
    }
}

/**
 * @param drawn lines of the [BoxLayout] that are there
 * @param lead my boxes minus those of the other player
 */
data class BoxBoard(val drawn: Set<Int>, val lead: Int)

object BoxDetector {
    /**
     * Round dots, all the same, evenly spread over the width of the screen. A skin can change their
     * color and what is behind them.
     */
    fun findGrid(f: Frame): BoxGrid? {
        var best: BoxGrid? = null
        for (dots in 3..10) {
            val grid = findGrid(f, dots) ?: continue
            if (best == null || grid.layout.boxes > best.layout.boxes) best = grid
        }
        return best
    }

    private fun findGrid(f: Frame, dots: Int): BoxGrid? {
        val pitch = f.width / dots.toFloat()
        // How complete is the circle around each point of the columns of dots.
        val edges = IntArray(f.height * dots)
        for (i in 0 until DIRECTIONS) {
            val dx = pitch * DOT * cos(i * 2 * PI / DIRECTIONS).toFloat()
            val dy = pitch * DOT * sin(i * 2 * PI / DIRECTIONS).toFloat()
            for (y in 0 until f.height) for (c in 0 until dots) {
                val x = pitch * (c + 0.5f)
                val inside = f.at((x + dx * 0.78f).toInt(), (y + 0.5f + dy * 0.78f).toInt())
                val outside = f.at((x + dx * 1.22f).toInt(), (y + 0.5f + dy * 1.22f).toInt())
                if (!inside.near(outside, 40)) edges[y * dots + c]++
            }
        }
        val full = IntArray(f.height) { y -> (0 until dots).count { edges[y * dots + it] >= DIRECTIONS * 7 / 8 } }
        // Something may hide one of them.
        fun isRow(y: Float) = (-1..1).any { y.toInt() + it in full.indices && full[y.toInt() + it] >= dots - 1 }

        var top = 0
        var rows = 0
        for (y in full.indices) {
            if (full[y] < dots - 1) continue
            var count = 1
            while (isRow(y + 0.5f + count * pitch)) count++
            if (count > rows) {
                rows = count
                top = y
            }
        }
        if (rows < 3) return null
        // A pixel or two up or down make no difference: take the middle.
        val same = (top..minOf(top + 8, full.lastIndex)).filter { y ->
            (0 until rows).all { isRow(y + 0.5f + it * pitch) } && full[y] >= dots - 1
        }
        val grid = BoxGrid(dots - 1, rows - 1, pitch / 2, same.average().toFloat() + 0.5f, pitch)
        return grid.takeIf { sameDots(f, it) }
    }

    private fun sameDots(f: Frame, g: BoxGrid): Boolean {
        val colors = (0..g.rows).flatMap { r -> (0..g.columns).map { c -> g.dot(c, r).let { f.at(it.x.toInt(), it.y.toInt()) } } }
        return colors.any { usual -> colors.count { it.near(usual, 60) } >= colors.size * 0.8f }
    }

    /**
     * Reads the lines, or null while something moves over the board.
     * @param turn tells which side of the header is mine; each player's color is shown there.
     */
    fun read(f: Frame, g: BoxGrid, turn: Turn): BoxBoard? {
        val side = if (turn.x > f.width / 2f) 1 else -1
        val mine = playerColor(f, turn.x + side * 18.25f, turn.y)
        val theirs = playerColor(f, f.width - turn.x - side * 18.25f, turn.y)
        val drawn = findLines(f, g, listOfNotNull(mine, theirs)) ?: return null

        var lead = 0
        var owned = 0
        var closed = 0
        if (mine != null && theirs != null) for (box in 0 until g.layout.boxes) {
            val corner = g.dot(box % g.columns, box / g.columns)
            val color = mean(f, corner.x + g.pitch / 2, corner.y + g.pitch / 2, g.pitch * 0.2f, g.pitch * 0.2f)
            val gaps = hueGap(color, mine) to hueGap(color, theirs)
            if (g.layout.around[box].all { it in drawn }) {
                closed++
                if (saturation(color) > 0.25f) {
                    owned++
                    lead += gaps.second.compareTo(gaps.first)
                }
            } else if (saturation(color) > 0.45f && minOf(gaps.first, gaps.second) < 5f && drawn.isNotEmpty() &&
                g.layout.around[box].count { it in drawn } == 3) {
                return null // the last line of this box is there: it was missed
            }
        }
        // The last one closed is still being filled. With some skins, none ever is.
        if (owned in 1 until closed) return null
        return BoxBoard(drawn, lead)
    }

    /**
     * What is between two dots.
     * @param before how much it differs from what is above it, or on its left
     * @param after the same for what is below it, or on its right
     */
    private class Strip(val color: Int, val before: Int, val after: Int) {
        val stands get() = minOf(before, after)
    }

    private fun strip(f: Frame, g: BoxGrid, line: Int): Strip {
        val (a, b) = g.ends(line)
        val x = (a.x + b.x) / 2
        val y = (a.y + b.y) / 2
        fun color(shift: Float, half: Float) =
            if (g.layout.isHorizontal(line)) mean(f, x, y + shift * g.pitch, g.pitch * 0.2f, half * g.pitch)
            else mean(f, x + shift * g.pitch, y, half * g.pitch, g.pitch * 0.2f)
        val middle = color(0f, 0.06f)
        return Strip(middle, gap(middle, color(-0.2f, 0.03f)), gap(middle, color(0.2f, 0.03f)))
    }

    private fun findLines(f: Frame, g: BoxGrid, players: List<Int>): Set<Int>? {
        val strips = List(g.layout.lines) { strip(f, g, it) }
        // Usually the lines have the colors shown in the header.
        val misses = strips.map { s -> players.minOfOrNull { gap(s.color, it) } ?: Int.MAX_VALUE }
        val matching = strips.indices.filterTo(HashSet()) { misses[it] < 50 }
        // The same color on one side can only be a box that this player closed.
        while (true) {
            val wrong = matching.filter { line ->
                listOf(-1 to strips[line].before, 1 to strips[line].after).any { (side, gap) ->
                    gap <= 30 && !(boxBeside(g, line, side)?.let { box -> g.layout.around[box].all { it in matching } } ?: false)
                }
            }
            if (wrong.isEmpty()) break
            matching.removeAll(wrong.toSet())
        }
        if (matching.isNotEmpty()) {
            // Something else that looks like a line: still being drawn, or a color that is not expected.
            val odd = strips.indices.any { it !in matching && strips[it].stands > if (misses[it] < 90) 30 else 45 }
            return if (odd) null else matching
        }
        // No line yet, or a skin with colors of its own: there is nothing to see where a line is missing.
        val drawn = strips.indices.filter { strips[it].stands > 45 }
        if (strips.any { maxOf(it.before, it.after) > 32 && it.stands <= 45 }) return null
        // Lines have one color for each player, and go both ways: stripes of the background do not.
        val kinds = ArrayList<Int>()
        for (i in drawn) if (kinds.none { gap(it, strips[i].color) < 45 }) kinds.add(strips[i].color)
        val flat = drawn.count { g.layout.isHorizontal(it) }
        return if (kinds.size > 2 || drawn.size > 8 && (flat == 0 || flat == drawn.size)) null else drawn.toSet()
    }

    /** The box above or on the left of a line, or on the other [side] when it is positive. */
    private fun boxBeside(g: BoxGrid, line: Int, side: Int): Int? {
        val c = g.layout.column(line) - if (!g.layout.isHorizontal(line) && side < 0) 1 else 0
        val r = g.layout.row(line) - if (g.layout.isHorizontal(line) && side < 0) 1 else 0
        return if (c in 0 until g.columns && r in 0 until g.rows) r * g.columns + c else null
    }

    private fun gap(a: Int, b: Int) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    private fun mean(f: Frame, x: Float, y: Float, halfWidth: Float, halfHeight: Float): Int {
        val sum = FloatArray(3)
        val nx = (halfWidth * 2).toInt().coerceAtLeast(1)
        val ny = (halfHeight * 2).toInt().coerceAtLeast(1)
        for (i in 0 until nx) for (j in 0 until ny) {
            f.blend(x + ((i + 0.5f) / nx * 2 - 1) * halfWidth, y + ((j + 0.5f) / ny * 2 - 1) * halfHeight, sum, 0)
        }
        return argb((sum[0] / (nx * ny)).toInt(), (sum[1] / (nx * ny)).toInt(), (sum[2] / (nx * ny)).toInt())
    }

    /** The disk with the score, next to the avatar. */
    private fun playerColor(f: Frame, x: Float, turnY: Float) =
        SceneDetector.medianColor(f, x.toInt(), (turnY - 32.5f).toInt(), 11, minPixels = 60) { saturation(it) > 0.3f }

    private fun hueGap(a: Int, b: Int) = abs(hue(a) - hue(b)).let { minOf(it, 360f - it) }

    private const val DIRECTIONS = 16
    /** Radius of a dot, compared with [BoxGrid.pitch]. */
    private const val DOT = 0.2f
}
