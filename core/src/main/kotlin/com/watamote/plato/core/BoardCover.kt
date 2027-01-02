package com.watamote.plato.core

import kotlin.math.hypot

/**
 * What our own drawing hides of a board: a frame along the sides of two squares, and an arrow from each
 * square of its [way] to the next one. Everything is counted in squares, from the top left corner of the
 * board; the squares themselves are numbered row by row from there.
 * @param size squares in a row
 * @param way the first one and the last one have the frames
 * @param frame how far the frames go from the sides of their square
 * @param arrow half the width of an arrow, and the same for its [head]
 * @param headLength how long the head is
 */
class BoardCover(
    val size: Int, val way: List<Int>, private val frame: Float, private val arrow: Float, private val head: Float, private val headLength: Float
) {
    /** What hides a point. */
    enum class By { NOTHING, FRAME, ARROW }

    /** The squares that are hidden in part. */
    val squares: Set<Int> = (0 until size * size).filterTo(HashSet()) { s -> isOver(s) }

    private fun isOver(square: Int): Boolean {
        for (i in 0 until FINE * FINE) {
            if (at(square, (i % FINE + 0.5f) / FINE, (i / FINE + 0.5f) / FINE) != By.NOTHING) return true
        }
        return false
    }

    /** What is at this point of a square: [x] and [y] go from 0 to 1. */
    fun at(square: Int, x: Float, y: Float): By {
        if ((square == way.first() || square == way.last()) && minOf(x, y, minOf(1 - x, 1 - y)) < frame) return By.FRAME
        val px = square % size + x
        val py = square / size + y
        for (i in 1 until way.size) if (isOnArrow(way[i - 1], way[i], px, py)) return By.ARROW
        return By.NOTHING
    }

    private fun isOnArrow(from: Int, to: Int, px: Float, py: Float): Boolean {
        val x0 = from % size + 0.5f
        val y0 = from / size + 0.5f
        val x = to % size + 0.5f - x0
        val y = to / size + 0.5f - y0
        val length = hypot(x, y)
        // It starts and ends beside what is on the squares.
        val along = ((px - x0) * x + (py - y0) * y) / length - ASIDE
        val end = length - 2 * ASIDE
        val aside = kotlin.math.abs((px - x0) * y - (py - y0) * x) / length
        return along > -arrow && along < end + arrow && aside < if (along > end - headLength) head else arrow
    }

    companion object {
        // How it is drawn, in sp; the frames are inside their square, this far from its sides.
        const val FRAME_INSET = 1.9f
        const val FRAME_WIDTH = 3.5f
        const val FRAME_SHADOW = 5f
        /** Half the width of an arrow where it starts, then where its head begins, and of the head. */
        const val TAIL = 1.5f
        const val NECK = 3f
        const val HEAD = 8f
        const val HEAD_LENGTH = 13f
        const val ARROW_SHADOW = 2.5f
        /** Shorter ones are not drawn. */
        const val SHORTEST_ARROW = 24f
        /** How far from the middle of a square an arrow starts or ends, in squares. */
        const val ASIDE = 0.42f

        /** Blurred sides, and a bit more. */
        private const val MARGIN = 0.5f
        private const val FINE = 20

        /** @param sp how many squares are in one sp */
        fun of(size: Int, way: List<Int>, sp: Float): BoardCover {
            val around = ARROW_SHADOW / 2 + MARGIN
            return BoardCover(
                size, way, (FRAME_INSET + FRAME_SHADOW / 2 + MARGIN) * sp, (NECK + around) * sp, (HEAD + around) * sp, (HEAD_LENGTH + around) * sp
            )
        }
    }
}
