package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Follows the ball during a shot and works out how it rolls. While it slows down the ball goes
 * through every lower speed, so one shot also tells how far all the weaker ones go.
 */
class RollTrack(private val scene: Scene, private val aim: Aim) {
    private val times = ArrayList<Float>()
    private val points = ArrayList<Pt>()

    /** Where the ball was last seen. */
    val last get() = points.lastOrNull() ?: scene.ball

    fun add(seconds: Float, at: Pt) {
        times.add(seconds)
        points.add(at)
    }

    /** @return what the shot teaches, or null when the ball did not do what was expected. */
    fun measure(power: PowerModel): PowerModel.Shot? {
        if (aim.percent < 3f) return null
        val trail = ShotPlanner.trail(scene, aim.angle, points) ?: return null
        val rolled = trail.rolled
        if (rolled.isEmpty() || rolled.last() < 12f) return null
        val seen = times.take(rolled.size).map { it.toDouble() }.toDoubleArray()
        return Fit(rolled, seen, trail.bounces, aim.percent.toDouble(), power).solve()
    }

    /** Finds the motion that passes through all the observations. */
    private inner class Fit(
        val rolled: FloatArray, val seen: DoubleArray, val bounces: FloatArray,
        val percent: Double, power: PowerModel
    ) {
        val expected = power.law(scene.ground)
        val rebound = power.rebound.toDouble()
        val touched = bounces.count { it < rolled.last() - 2f }
        val start = rolled.indexOfFirst { it > 1.5f }.coerceAtLeast(1)

        fun solve(): PowerModel.Shot? {
            if (rolled[start] <= 1.5f) return null
            // The speed over the first images, then the friction that explains the whole distance.
            val soon = (start..rolled.lastIndex).firstOrNull { rolled[it] > rolled[start] + rolled.last() * 0.2f } ?: start
            val from = if (soon > start) start else start - 1
            val speed = ((rolled[soon] - rolled[from]) / (seen[soon] - seen[from]).coerceAtLeast(0.02)).coerceIn(5.0, 5000.0) * 1.1
            // Nothing is seen before the ball moves: that may be long after the last image of it lying still.
            val left = (seen[start] - rolled[start] / speed).coerceAtLeast(seen[start - 1])
            val steps = doubleArrayOf(0.02, 0.2, 0.3, 0.5, 0.05)
            // Several kinds of friction to start from: none leads everywhere.
            val best = doubleArrayOf(1.0, 5.0, 25.0).map {
                val shape = expected.shape * it
                val x = percent / shape
                val drag = speed / rolled.last() * (1 - ln(1 + x) / x)
                val first = doubleArrayOf(left, ln(speed), ln(drag), ln(shape), rebound)
                minimize(first, steps, 250, ::cost)
            }.minByOrNull(::cost)!!.let { minimize(it, steps, 250, ::cost) }
            val error = error(best)
            if (error > 4.0) return null

            val shape = exp(best[3])
            val extra = shape * exp(best[1]) / percent
            val law = RollLaw((extra / exp(best[2])).toFloat(), shape.toFloat())
            // A few images after a wall are needed to see what it did.
            val told = touched > 0 && rolled.count { it > bounces[0] + 4f } >= 4
            // The end was not seen: what happens at low speed is a guess.
            val unseen = (lastSpeed / exp(best[1])).toFloat()
            return PowerModel.Shot(
                scene.ground, percent.toFloat(), exp(best[1]).toFloat(), law, if (told) best[4].toFloat() else null,
                doubt = 0.05f + 0.4f * unseen + 0.03f * error.toFloat()
            )
        }

        private val computed = DoubleArray(rolled.size)
        private var lastSpeed = 0.0

        /** Squared distance to the observations, in pixels, plus what is unlikely by itself. */
        fun cost(p: DoubleArray): Double {
            move(p)
            var sum = 0.0
            for (i in computed.indices) {
                val miss = abs(computed[i] - rolled[i])
                sum += if (miss < 3) miss * miss else 6 * miss - 9 // do not let a few bad points rule
            }
            fun unlikely(value: Double, usual: Double, spread: Double) = ((value - usual) / spread).let { it * it }
            return sum + unlikely(p[3], ln(expected.shape.toDouble()), 0.8) + unlikely(p[2], 0.2, 1.5) +
                unlikely(p[4], rebound, 0.06) + (if (p[4] > 1.02) 1e4 * (p[4] - 1.02) else 0.0)
        }

        fun error(p: DoubleArray): Double {
            move(p)
            return sqrt(computed.indices.sumOf { (computed[it] - rolled[it]).let { d -> d * d } } / computed.size)
        }

        /** Distance rolled at each observation: friction is `drag * (speed + extra)`. */
        private fun move(p: DoubleArray) {
            val drag = exp(p[2])
            var speed = exp(p[1])
            val extra = exp(p[3]) * speed / percent
            var from = p[0]
            var done = 0.0
            var next = 0
            fun moved(t: Double) = (speed + extra) * (1 - exp(-drag * t)) / drag - extra * t
            for (i in seen.indices) {
                while (true) {
                    val stops = ln(1 + speed / extra) / drag
                    val t = (seen[i] - from).coerceIn(0.0, stops)
                    val here = done + moved(t)
                    if (next >= touched || here <= bounces[next]) {
                        computed[i] = here
                        lastSpeed = (speed + extra) * exp(-drag * t) - extra
                        break
                    }
                    // It met a wall on the way: when? The distance grows less and less, so this
                    // always converges from below.
                    val leg = bounces[next] - done
                    var hit = 0.0
                    repeat(12) {
                        val now = (speed + extra) * exp(-drag * hit) - extra
                        hit += (leg - moved(hit)) / now.coerceAtLeast(1e-3)
                    }
                    hit = hit.coerceAtMost(t)
                    speed = (p[4] * ((speed + extra) * exp(-drag * hit) - extra)).coerceAtLeast(1e-3)
                    from += hit
                    done = bounces[next].toDouble()
                    next++
                }
            }
        }
    }
}

/**
 * Lowest point of [f] around [start], by moving a simplex downhill (Nelder and Mead).
 * @param steps how far to look at first in each direction
 */
internal fun minimize(start: DoubleArray, steps: DoubleArray, rounds: Int, f: (DoubleArray) -> Double): DoubleArray {
    val n = start.size
    val points = Array(n + 1) { i -> start.copyOf().also { if (i > 0) it[i - 1] += steps[i - 1] } }
    val values = DoubleArray(n + 1) { f(points[it]) }
    repeat(rounds) {
        val best = values.indices.minByOrNull { values[it] }!!
        val worst = values.indices.maxByOrNull { values[it] }!!
        if (values[worst] - values[best] < 1e-6) return points[best]
        val center = DoubleArray(n) { k -> points.indices.sumOf { if (it == worst) 0.0 else points[it][k] } / n }
        fun along(t: Double) = DoubleArray(n) { center[it] + t * (points[worst][it] - center[it]) }
        fun replace(p: DoubleArray, value: Double) {
            points[worst] = p
            values[worst] = value
        }
        val mirrored = along(-1.0)
        val value = f(mirrored)
        when {
            value < values[best] -> {
                val further = along(-2.0)
                val gained = f(further)
                if (gained < value) replace(further, gained) else replace(mirrored, value)
            }
            values.indices.any { it != worst && value < values[it] } -> replace(mirrored, value)
            else -> {
                val closer = if (value < values[worst]) along(-0.5) else along(0.5)
                val gained = f(closer)
                if (gained < minOf(value, values[worst])) replace(closer, gained)
                else for (i in points.indices) if (i != best) {
                    points[i] = DoubleArray(n) { (points[i][it] + points[best][it]) / 2 }
                    values[i] = f(points[i])
                }
            }
        }
    }
    return points[values.indices.minByOrNull { values[it] }!!]
}
