package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Where a "4 in a row" grid is on screen. */
data class FourGrid(val left: Float, val top: Float, val width: Float, val height: Float) {
    val bottom get() = top + height
    val cellRadius get() = width * 0.061f

    /** Rows count from the bottom, like in [FourSolver]. */
    fun center(column: Int, row: Int) = Pt(
        left + width * (0.0725f + 0.1425f * column),
        top + height * (0.0853f + 0.1659f * (FourSolver.ROWS - 1 - row))
    )
}

/** Pieces as [FourSolver] bitboards. */
data class FourBoard(val mine: Long, val theirs: Long)

object FourDetector {
    /**
     * Seven columns of six round openings, centered on the screen.
     * @param known where the grid was the last time: that is much faster to check
     */
    fun findGrid(f: Frame, known: FourGrid? = null): FourGrid? =
        known?.takeIf { completeness(f, it) >= COMPLETE }
            // The ring around the last piece can break one of these lines, never the three of them.
            ?: listOf(1, 3, 5).firstNotNullOfOrNull { flatPanel(f, (f.width * (0.0211f + 0.1370f * it)).toInt()) }
            ?: roundOpenings(f)

    /**
     * The usual look: a panel of one color.
     * @param x a column of the screen that runs between two columns of the grid.
     */
    private fun flatPanel(f: Frame, x: Int): FourGrid? {
        var start = 0
        for (y in 1..f.height) {
            if (y < f.height && f.at(x, y).near(f.at(x, start), 24)) continue
            if (y - start in f.width * 6 / 10..f.width * 11 / 10) {
                val height = (y - start).toFloat()
                val width = height * 690f / 592f
                val grid = FourGrid((f.width - width) / 2f, start.toFloat(), width, height)
                if (grid.left >= 0f && looksLikeGrid(f, grid, f.at(x, start + 2))) return grid
            }
            start = y
        }
        return null
    }

    private fun looksLikeGrid(f: Frame, g: FourGrid, panel: Int): Boolean {
        fun isPanel(a: Pt, b: Pt) = f.at(((a.x + b.x) / 2).toInt(), ((a.y + b.y) / 2).toInt()).near(panel, 24)
        for (c in 0 until FourSolver.COLUMNS) for (r in 0 until FourSolver.ROWS) {
            val p = g.center(c, r)
            if (f.at(p.x.toInt(), p.y.toInt()).near(panel, 30)) return false
            if (c > 0 && r > 0 && !isPanel(p, g.center(c - 1, r - 1))) return false
        }
        return true
    }

    /**
     * A skin can look like anything, but it keeps the size of the grid and its round openings: the
     * color changes all around each of them. Only the height on the screen has to be found.
     */
    private fun roundOpenings(f: Frame): FourGrid? {
        val width = f.width * 690f / 720f
        val shape = FourGrid((f.width - width) / 2f, 0f, width, width * 592f / 690f)
        val places = f.height - shape.height.toInt()
        if (places <= 0) return null

        // How complete is the circle around each point on the axis of each column.
        val edges = IntArray(f.height * FourSolver.COLUMNS) {
            roundness(f, shape.center(it % FourSolver.COLUMNS, 0).x, it / FourSolver.COLUMNS + 0.5f, shape.cellRadius)
        }
        val scores = IntArray(places) { top ->
            var sum = 0
            for (r in 0 until FourSolver.ROWS) {
                val y = (top + shape.center(0, r).y).toInt()
                for (c in 0 until FourSolver.COLUMNS) sum += edges[y * FourSolver.COLUMNS + c]
            }
            sum
        }
        val best = scores.max()
        if (best < COMPLETE * FourSolver.COLUMNS * FourSolver.ROWS * DIRECTIONS) return null
        // A pixel or two up or down make no difference: take the middle.
        val top = scores.indices.filter { scores[it] >= best * 0.99f }.average().toFloat()
        return FourGrid(shape.left, top, shape.width, shape.height)
    }

    /** How much of the round openings can be seen there, from 0 to 1. */
    private fun completeness(f: Frame, g: FourGrid): Float {
        var sum = 0
        for (c in 0 until FourSolver.COLUMNS) for (r in 0 until FourSolver.ROWS) {
            val p = g.center(c, r)
            sum += roundness(f, p.x, p.y.toInt() + 0.5f, g.cellRadius)
        }
        return sum / (FourSolver.COLUMNS * FourSolver.ROWS * DIRECTIONS).toFloat()
    }

    /** In how many [DIRECTIONS] the color changes at this distance from a point. */
    private fun roundness(f: Frame, x: Float, y: Float, radius: Float): Int {
        var edges = 0
        for (i in 0 until DIRECTIONS) {
            val dx = radius * COS[i]
            val dy = radius * SIN[i]
            val inside = f.at((x + dx * 0.79f).toInt(), (y + dy * 0.79f).toInt())
            val outside = f.at((x + dx * 1.07f).toInt(), (y + dy * 1.07f).toInt())
            if (!inside.near(outside, 30)) edges++
        }
        return edges
    }

    /**
     * Reads the pieces, or null while something moves over the grid.
     * @param turn tells which side of the header is mine; each player's piece is shown there.
     */
    fun read(f: Frame, g: FourGrid, turn: Turn): FourBoard? {
        val side = if (turn.x > f.width / 2f) 1 else -1
        val y = turn.y - 24.3f
        val myPiece = shownPiece(f, turn.x + side * 40.5f, y)
        val theirPiece = shownPiece(f, f.width - turn.x - side * 40.5f, y)
        if (theirPiece.minOf { it.differenceWith(myPiece[myPiece.size / 2]) } < SAME_PIECE) return null

        val cells = Array(FourSolver.COLUMNS * FourSolver.ROWS) {
            val p = g.center(it % FourSolver.COLUMNS, it / FourSolver.COLUMNS)
            Look(f, p.x, p.y, g.width * PIECE_RADIUS)
        }
        val fromMine = FloatArray(cells.size) { i -> myPiece.minOf { cells[i].differenceWith(it) } }
        val fromTheirs = FloatArray(cells.size) { i -> theirPiece.minOf { cells[i].differenceWith(it) } }
        val last = lastPiece(f, g)
        // The usual limit fits all the skins seen so far; the others are there for odd ones.
        return listOf(SAME_PIECE, 14f, 27f).firstNotNullOfOrNull { limit ->
            var mine = 0L
            var theirs = 0L
            val empty = ArrayList<Look>()
            for (i in cells.indices) {
                val bit = FourSolver.bit(i % FourSolver.COLUMNS, i / FourSolver.COLUMNS)
                when {
                    minOf(fromMine[i], fromTheirs[i]) >= limit -> empty.add(cells[i])
                    fromMine[i] < fromTheirs[i] -> mine = mine or bit
                    else -> theirs = theirs or bit
                }
            }
            // It is my turn: the last piece is not mine, and certainly not an empty cell.
            FourBoard(mine, theirs).takeIf {
                isPossible(it) && areEmpty(empty) && (last == null || theirs and last != 0L)
            }
        }
    }

    /** The game draws a white ring around the last piece, once it has landed. Null when there is none. */
    fun lastPiece(f: Frame, g: FourGrid): Long? {
        var found: Long? = null
        for (c in 0 until FourSolver.COLUMNS) for (r in 0 until FourSolver.ROWS) {
            val p = g.center(c, r)
            val white = (0 until DIRECTIONS).count {
                val color = f.at((p.x + g.cellRadius * 1.05f * COS[it]).toInt(), (p.y + g.cellRadius * 1.05f * SIN[it]).toInt())
                minOf(color.red, color.green, color.blue) >= 225
            }
            if (white < DIRECTIONS * 7 / 8) continue
            if (found != null) return null // a white board
            found = FourSolver.bit(c, r)
        }
        return found
    }

    /** Pieces that match no player, because something hides the header, must not pass for empty cells. */
    private fun areEmpty(cells: List<Look>): Boolean {
        // The same drawing twice is not the background.
        for (i in cells.indices) for (j in 0 until i) {
            if (cells[i].contrast > 12f && cells[i].differenceWith(cells[j]) < 4f) return false
        }
        // On a plain board all the openings are the same.
        val usual = cells.maxByOrNull { a -> cells.count { it.differenceWith(a) < 2.5f } } ?: return true
        val plain = cells.count { it.differenceWith(usual) < 2.5f } > cells.size * 0.7f
        return !plain || cells.all { it.differenceWith(usual) < 15f }
    }

    /** The piece of a player as drawn next to the avatar; it is small, so its exact place matters. */
    private fun shownPiece(f: Frame, x: Float, y: Float): List<Look> {
        val out = ArrayList<Look>()
        for (radius in floatArrayOf(8.6f, 9f, 9.4f)) for (dy in -2..2) for (dx in -2..2) {
            out.add(Look(f, x + dx * 0.6f, y + dy * 0.8f, radius))
        }
        return out
    }

    /**
     * What a piece looks like, whatever its size: the average colors of a few patches in the middle
     * of it. The edge is left out, since some boards cover it.
     */
    private class Look(f: Frame, x: Float, y: Float, radius: Float) {
        private val colors = FloatArray(PATCHES.size * 3)
        private val mean = FloatArray(3)
        /** How far the patches are from the mean color. */
        val contrast: Float

        init {
            for ((p, points) in PATCHES.withIndex()) {
                var i = 0
                while (i < points.size) {
                    f.blend(x + points[i] * radius, y + points[i + 1] * radius, colors, p * 3)
                    i += 2
                }
                for (k in 0..2) {
                    colors[p * 3 + k] /= points.size / 2f
                    mean[k] += colors[p * 3 + k] / PATCHES.size
                }
            }
            var sum = 0f
            for (i in colors.indices) sum += (colors[i] - mean[i % 3]).let { it * it }
            contrast = sqrt(sum / colors.size)
        }

        /** 0 for the same picture. Both the colors and the drawing count. */
        fun differenceWith(piece: Look): Float {
            var gap = 0f
            var common = 0f
            for (i in colors.indices) {
                gap += abs(colors[i] - piece.colors[i])
                common += (colors[i] - mean[i % 3]) * (piece.colors[i] - piece.mean[i % 3])
            }
            val likeness = common / colors.size / (contrast * piece.contrast).coerceAtLeast(1f)
            // A plain piece has no drawing to compare.
            val drawing = minOf(piece.contrast / 15f, 1f)
            return gap / colors.size + 40f * drawing * (1f - likeness)
        }
    }

    /** No floating piece, and it is really my turn. */
    private fun isPossible(b: FourBoard): Boolean {
        val all = b.mine or b.theirs
        val lead = java.lang.Long.bitCount(b.theirs) - java.lang.Long.bitCount(b.mine)
        return FourSolver.possible(all) and all == 0L && lead in 0..1
    }

    private const val DIRECTIONS = 16
    private val COS = FloatArray(DIRECTIONS) { cos(it * 2 * PI / DIRECTIONS).toFloat() }
    private val SIN = FloatArray(DIRECTIONS) { sin(it * 2 * PI / DIRECTIONS).toFloat() }
    /** How much of the openings has to be seen for a grid. */
    private const val COMPLETE = 0.8f
    /** Below this difference two looks are the same piece: 1 to 10 for real pieces, above 30 for the rest. */
    private const val SAME_PIECE = 20f
    private const val PIECE_RADIUS = 0.058f

    /** 5 x 5 squares, without the corners that leave the middle of the piece; points as x, y pairs. */
    private val PATCHES: List<FloatArray> = run {
        val size = 5
        val fine = 4
        (0 until size * size).mapNotNull { patch ->
            val points = ArrayList<Float>()
            for (i in 0 until fine * fine) {
                val u = (patch % size + (i % fine + 0.5f) / fine) / size * 2 - 1
                val v = (patch / size + (i / fine + 0.5f) / fine) / size * 2 - 1
                if (u * u + v * v <= 1f) {
                    points.add(u * 0.7f)
                    points.add(v * 0.7f)
                }
            }
            points.toFloatArray().takeIf { it.size >= fine * fine }
        }
    }
}
