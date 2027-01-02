package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tells which ball is which. A ball turns in any direction: its number is rarely readable, a stripe
 * can show only its white end, and the number of a solid one is white too. So a ball is compared
 * with a model of both kinds turned in every direction, and the whole set has to make sense: each
 * number exists once.
 */
internal class PoolNumbers(private val picture: PoolDetector.Picture) {

    /** What is seen of a ball. */
    class Look(val color: Int, val isPlain: Boolean, val isLight: Boolean, val solid: Float, val stripe: Float)

    fun name(spots: List<PoolDetector.Spot>, before: PoolBalls?): PoolBalls {
        val balls = PoolBalls()
        if (spots.isEmpty()) return balls
        // No more than there are numbers: the doubtful ones are last.
        val seen = spots.sortedByDescending { it.score }.take(PoolTable.BALLS)
        val looks = Parallel.map(seen.size) { look(seen[it].x, seen[it].y) }
        val cost = seen.zip(looks) { spot, look ->
            FloatArray(PoolTable.BALLS) { number ->
                var c = cost(look, number)
                if (before != null) {
                    if (number !in before) c += GONE
                    else if (hypot(before.x[number] - spot.x, before.y[number] - spot.y) < 1f) c -= SAME
                }
                c
            }
        }
        val numbers = cheapest(cost)
        for ((ball, number) in numbers.withIndex()) if (cost[ball][number] < NOT_A_BALL) balls.put(number, seen[ball].x, seen[ball].y)
        return balls
    }

    /**
     * The cheapest way to give a different number to each ball: each one in turn takes the number that
     * suits it, and those that had it move to another one when that costs less.
     */
    private fun cheapest(cost: List<FloatArray>): IntArray {
        val size = PoolTable.BALLS
        // What each ball and each number adds to all of their costs; the last number stands for a ball that has none yet.
        val ofBall = DoubleArray(cost.size)
        val ofNumber = DoubleArray(size + 1)
        val owner = IntArray(size + 1) { -1 }
        for (ball in cost.indices) {
            owner[size] = ball
            val least = DoubleArray(size) { Double.MAX_VALUE }
            val from = IntArray(size) { size }
            val isDone = BooleanArray(size + 1)
            var at = size
            while (owner[at] >= 0) {
                isDone[at] = true
                var next = -1
                for (number in 0 until size) {
                    if (isDone[number]) continue
                    val more = cost[owner[at]][number] - ofBall[owner[at]] - ofNumber[number]
                    if (more < least[number]) {
                        least[number] = more
                        from[number] = at
                    }
                    if (next < 0 || least[number] < least[next]) next = number
                }
                val step = least[next]
                for (number in 0..size) {
                    if (isDone[number]) {
                        ofBall[owner[number]] += step
                        ofNumber[number] -= step
                    } else if (number < size) least[number] -= step
                }
                at = next
            }
            while (at != size) {
                owner[at] = owner[from[at]]
                at = from[at]
            }
        }
        return IntArray(cost.size).also { out -> for (number in 0 until size) if (owner[number] >= 0) out[owner[number]] = number }
    }

    private fun cost(look: Look, number: Int): Float {
        if (number == 0) return if (look.isPlain && look.isLight) 0f else WRONG
        if (number == 8) return if (look.isPlain && !look.isLight) 0f else WRONG
        if (look.isPlain) return WRONG
        val color = COLORS[(number - 1) % 8]
        val far = hypot(hypot((look.color.red - color.red).toFloat(), (look.color.green - color.green).toFloat()), (look.color.blue - color.blue).toFloat())
        return far / 60 + 12 * if (number < 8) look.solid else look.stripe
    }

    /** White or gray, as the digits are. */
    private fun isGray(c: Int) = saturation(c) < 0.3f || brightness(c) < 0.15f

    fun look(x: Float, y: Float): Look {
        val r = PoolTable.RADIUS
        val colors = IntArray(POINTS.size) { picture.color(x + POINTS[it][0] * r, y + POINTS[it][1] * r) }
        val vivid = colors.filter { saturation(it) > 0.45f && brightness(it) * saturation(it) > 0.15f }
        // The line that shows where another ball will go can be drawn over this one.
        if (colors.count { isGray(it) && brightness(it) < 0.3f } > colors.size / 2) return Look(0, true, false, 1f, 1f)
        if (vivid.size < colors.size / 10) return Look(0, true, true, 1f, 1f)
        fun middle(channel: (Int) -> Int) = vivid.map(channel).sorted()[vivid.size / 2]
        val color = argb(middle { it.red }, middle { it.green }, middle { it.blue })
        val gray = BooleanArray(colors.size) { isGray(colors[it]) }
        return Look(color, false, false, misfit(gray, SOLIDS), misfit(gray, STRIPES))
    }

    /** The part of the ball that does not look like the closest of these models. */
    private fun misfit(gray: BooleanArray, models: Array<LongArray>): Float {
        val seen = LongArray(WORDS)
        for (i in gray.indices) if (gray[i]) seen[i / 64] = seen[i / 64] or (1L shl (i % 64))
        return models.minOf { model -> (0 until WORDS).sumOf { java.lang.Long.bitCount(model[it] xor seen[it]) } }.toFloat() / gray.size
    }

    private companion object {
        /** Yellow, blue, red, purple, orange, green, maroon. */
        val COLORS = intArrayOf(
            argb(250, 195, 40), argb(25, 55, 165), argb(250, 45, 40), argb(60, 20, 140), argb(252, 110, 38), argb(33, 84, 10), argb(88, 12, 18)
        )
        const val WRONG = 30f
        const val NOT_A_BALL = 25f
        /** A ball that was not there a moment ago. */
        const val GONE = 4f
        const val SAME = 6f

        /** How far from its axis the white end of a stripe goes, and from its middle the disc of the number, as cosines. */
        const val END = 0.66f
        const val DISC = 0.88f

        /** Points of a ball, but for its edge and the large reflection of the lamp; the ball has a radius of 1. */
        val POINTS: List<FloatArray> = (-7..7).flatMap { i -> (-7..7).map { k -> floatArrayOf(i * 0.125f, k * 0.125f) } }
            .filter { (x, y) -> hypot(x, y) < 0.86f && hypot(x + 0.33f, y + 0.36f) > 0.44f && hypot(x - 0.6f, y - 0.48f) > 0.15f && hypot(x + 0.68f, y - 0.2f) > 0.12f }
            .map { (x, y) -> floatArrayOf(x, y, sqrt(1 - x * x - y * y)) }
        val WORDS = (POINTS.size + 63) / 64

        /** Directions spread over half a sphere, towards the one who looks. */
        val DIRECTIONS: List<FloatArray> = (0 until 260).map {
            val z = (it + 0.5f) / 260
            val a = it * 2.3999632f
            val r = sqrt(1 - z * z)
            floatArrayOf(r * cos(a), r * sin(a), z)
        }

        /** The white points of a solid ball whose number is there; the last one shows no number. */
        val SOLIDS: Array<LongArray> = (DIRECTIONS.map { d -> model { dot(it, d) > DISC } } + model { false }).toTypedArray()

        /** The same for stripes, whose number is somewhere on the colored band. */
        val STRIPES: Array<LongArray> = DIRECTIONS.flatMap { axis ->
            val (ux, uy, uz) = across(axis)
            val v = floatArrayOf(axis[1] * uz - axis[2] * uy, axis[2] * ux - axis[0] * uz, axis[0] * uy - axis[1] * ux)
            (0 until 16).map { k ->
                val c = cos(k * PI.toFloat() / 8)
                val s = sin(k * PI.toFloat() / 8)
                floatArrayOf(ux * c + v[0] * s, uy * c + v[1] * s, uz * c + v[2] * s)
            }.filter { it[2] > -0.3f }.map { number -> model { abs(dot(it, axis)) > END || dot(it, number) > DISC } }
        }.toTypedArray()

        fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

        /** A direction at a right angle from another one. */
        fun across(d: FloatArray): FloatArray {
            val length = hypot(d[0], d[1])
            return if (length < 0.01f) floatArrayOf(1f, 0f, 0f) else floatArrayOf(-d[1] / length, d[0] / length, 0f)
        }

        fun model(isWhite: (FloatArray) -> Boolean): LongArray {
            val bits = LongArray(WORDS)
            POINTS.forEachIndexed { i, p -> if (isWhite(p)) bits[i / 64] = bits[i / 64] or (1L shl (i % 64)) }
            return bits
        }
    }
}
