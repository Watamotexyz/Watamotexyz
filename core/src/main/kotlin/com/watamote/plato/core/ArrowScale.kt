package com.watamote.plato.core

import kotlin.math.abs

/**
 * The shot being prepared by the player.
 * @param angle in radians, screen axes (y down)
 * @param sure false when it can be stronger than [percent]: the end of the arrow is not on the screen
 */
data class Aim(val angle: Float, val percent: Float, val sure: Boolean = true)

/**
 * How long the arrow of the game is for each strength. Two screenshots gave a first idea of it; then
 * it follows the strengths that the game writes next to the ball.
 */
class ArrowScale {
    /** The last length seen for each strength, or 0. */
    private val tips = FloatArray(101)
    private var start = START
    private var slope = SLOPE

    /** How many strengths were compared. */
    val known get() = tips.count { it > 0f }

    /** Distance from the center of the ball to the tip, in frame pixels. */
    fun tip(percent: Float) = start + slope * percent

    fun percent(tip: Float) = ((tip - start) / slope).coerceIn(1f, 100f)

    /** @param written the strength that the game writes, if it could be read */
    fun aim(arrow: Arrow, written: Int?): Aim {
        val measured = percent(arrow.tip)
        return when {
            written == null -> Aim(arrow.angle, measured, sure = !arrow.isCut)
            arrow.isCut -> if (written > measured - LIKELY) Aim(arrow.angle, written.toFloat()) else Aim(arrow.angle, measured, sure = false)
            abs(written - measured) > LIKELY -> Aim(arrow.angle, measured)
            else -> {
                learn(written, arrow.tip)
                // The length tells more than the rounded number.
                Aim(arrow.angle, percent(arrow.tip).coerceIn(written - 0.5f, written + 0.5f))
            }
        }
    }

    private fun learn(written: Int, tip: Float) {
        if (written !in 1..100) return
        tips[written] = if (tips[written] == 0f) tip else 0.7f * tips[written] + 0.3f * tip
        fit()
    }

    /** The line through the lengths seen. */
    private fun fit() {
        repeat(4) {
            var n = 0f
            var x = 0f
            var y = 0f
            var xx = 0f
            var xy = 0f
            fun add(percent: Float, tip: Float, weight: Float) {
                n += weight
                x += weight * percent
                y += weight * tip
                xx += weight * percent * percent
                xy += weight * percent * tip
            }
            for (percent in SEEN) add(percent, START + SLOPE * percent, 1f)
            for (percent in 1..100) if (tips[percent] > 0f) {
                // A number read wrong must not count.
                val miss = (tips[percent] - tip(percent.toFloat())) / 4
                add(percent.toFloat(), tips[percent], 1 / (1 + miss * miss))
            }
            slope = ((n * xy - x * y) / (n * xx - x * x)).coerceIn(0.5f * SLOPE, 2 * SLOPE)
            start = (y - slope * x) / n
        }
    }

    fun save() = tips.indices.filter { tips[it] > 0f }.joinToString(";") { "$it:${tips[it]}" }

    companion object {
        private const val START = 17.7f
        private const val SLOPE = 1.342f
        /** The strengths of the screenshots. */
        private val SEEN = floatArrayOf(19f, 69f)
        /** Beyond this difference, one of the two was read wrong. */
        private const val LIKELY = 12f

        fun load(saved: String) = ArrowScale().apply {
            for (part in saved.split(";")) {
                val percent = part.substringBefore(":").toIntOrNull() ?: continue
                val tip = part.substringAfter(":").toFloatOrNull() ?: continue
                if (percent in 1..100 && tip > 0f && tip < 400f) tips[percent] = tip
            }
            fit()
        }
    }
}
