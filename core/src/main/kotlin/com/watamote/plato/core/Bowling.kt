package com.watamote.plato.core

import kotlin.math.sqrt

/**
 * The lane of a game of bowling. On it, lengths are in widths of the lane: [Pt.x] goes to the right
 * from its middle, and [Pt.y] goes from the player to the pins, starting at the foul line.
 * @param slope how much wider half of the lane gets with each pixel further down
 */
data class BowlingLane(val middle: Float, val horizon: Float, val slope: Float, val foul: Float) {
    fun width(y: Float) = 2 * slope * (y - horizon)
    private val depth = FOUL * (foul - horizon)

    fun onLane(p: Pt) = Pt((p.x - middle) / width(p.y), depth / (p.y - horizon) - FOUL)
    fun onScreen(p: Pt): Pt {
        val y = horizon + depth / (p.y + FOUL)
        return Pt(middle + p.x * width(y), y)
    }

    fun scaled(by: Float) = BowlingLane(middle * by, horizon * by, slope, foul * by)
    fun from(x: Int, y: Int) = BowlingLane(middle - x, horizon - y, slope, foul - y)

    companion object {
        /** From the eye to the foul line. */
        private const val FOUL = 4.258f
    }
}

object Bowling {
    const val PINS = 10
    /** From the foul line to the first pin. */
    const val LENGTH = 8.65f
    /** Between two pins of a row. */
    const val SPACING = 0.257f
    const val BALL = 0.085f
    const val PIN = 0.05f
    /** Where the ball waits. */
    val START = Pt(-0.124f, -0.71f)

    /** The places of the pins, in the order that bowlers use: from the first to the last row, and from the left. */
    val SPOTS: List<Pt> = (0 until 4).flatMap { row -> (0..row).map { Pt((it - row / 2f) * SPACING, LENGTH + row * SPACING * sqrt(0.75f)) } }

    /** Which ones stand, as people write it: "1, 2, 4". */
    fun names(pins: Collection<Int>) = pins.sorted().joinToString(", ") { "${it + 1}" }
}

/** All that can be seen when it is time to throw. */
data class BowlingSight(
    val lane: BowlingLane,
    /** Middle of the ball in pixels, and its radius. */
    val ball: Pt, val radius: Float,
    /** Its color. */
    val color: Int
) {
    /** Where it touches the floor. */
    val from get() = lane.onLane(Pt(ball.x, ball.y + 0.9f * radius))
}
