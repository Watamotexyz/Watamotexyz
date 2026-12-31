package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Follows the ball during a shot and works out how it rolls. While it slows down the ball goes
 * through every lower speed, so one shot also tells how far all the weaker ones go.
 */
class RollTrack(private val scene: Scene, private val aim: Aim) {
    private val times = ArrayList<Float>()
    private val points = ArrayList<Pt>()

    /**
     * @param told about each ground that the ball crossed long enough
     * @param arrival what happened at the hole, when the ball got there
     */
    class Lesson(val told: List<PowerModel.Shot>, val arrival: PowerModel.Arrival?)

    fun add(seconds: Float, at: Pt) {
        times.add(seconds)
        points.add(at)
    }

    /**
     * @param isGone the ball was not found any more at the end
     * @return what the shot teaches, or null when the ball did not do what was expected
     */
    fun measure(power: PowerModel, isGone: Boolean = false): Lesson? {
        if (aim.percent < 3f) return null
        val trail = ShotPlanner.trail(scene, aim.angle, points) ?: return null
        val rolled = trail.rolled
        if (rolled.isEmpty() || rolled.last() < 12f) return null
        // Enough to know the motion well, few enough to be quick.
        val kept = rolled.indices.filter { it % (1 + rolled.size / MOST_POINTS) == 0 || it == rolled.lastIndex || rolled[it] < 0.1f * rolled.last() }
        val fit = Fit(
            FloatArray(kept.size) { rolled[kept[it]] }, DoubleArray(kept.size) { times[kept[it]].toDouble() },
            trail, aim.percent.toDouble(), power
        )
        val motion = fit.solve() ?: return null
        return Lesson(fit.lessons(motion), arrival(trail, fit, motion, isGone))
    }

    private fun arrival(trail: ShotPlanner.Trail, fit: Fit, motion: DoubleArray, isGone: Boolean): PowerModel.Arrival? {
        val hole = trail.hole ?: return null
        val seen = trail.rolled.size
        // Farther, it was too long unseen to know what it did there.
        val speed = fit.speedAt(motion, trail.length.toDouble())
        if (speed <= 0f || trail.length - trail.rolled.last() > 12f + 0.1f * fit.pixels(motion, speed)) return null
        fun toHole(point: Int) = hypot(points[point].x - hole.x, points[point].y - hole.y)
        val after = (seen until points.size).filter { toHole(it) > 14f }
        // Too far away too soon: it fell, and the game put it back somewhere else.
        val isBack = after.isNotEmpty() && toHole(after[0]) > 25f + 1.3f * fit.pixels(motion, speed) * (times[after[0]] - times[seen - 1])
        return when {
            isBack -> PowerModel.Arrival(speed, fell = true)
            after.size >= 3 -> PowerModel.Arrival(speed, fell = false)
            after.isEmpty() && (isGone || toHole(points.lastIndex) < 5f) -> PowerModel.Arrival(speed, fell = true)
            else -> null
        }
    }

    /** Finds the motion that passes through all the observations: every ground has its own friction, `drag * (speed + extra)`. */
    private class Fit(
        val rolled: FloatArray, val seen: DoubleArray, val trail: ShotPlanner.Trail, val percent: Double, val power: PowerModel
    ) {
        /** Only what happened before the ball was last seen. */
        val count = trail.changes.count { it < rolled.last() - 2f }.coerceAtLeast(1)
        val changes = trail.changes
        val kinds = trail.grounds.take(count).filterNotNull().distinct()
        /** For each change, the new ground as an index in [kinds], or -1 for a rebound. */
        val grounds = IntArray(count) { kinds.indexOf(trail.grounds[it]) }
        val expected = power.law(kinds[0])
        val levels = DoubleArray(kinds.size) { ln(power.law(kinds[it]).level.toDouble()) }
        val rebound = power.rebound.toDouble()
        val start = rolled.indexOfFirst { it > 1.5f }.coerceAtLeast(1)

        /** @return time it left, then the logarithms of its speed, of the shape and, after the rebound, of the drag on each ground */
        fun solve(): DoubleArray? {
            if (rolled.size < 2 || rolled[start] <= 1.5f) return null
            // The speed over the first images, then the friction that explains the whole distance.
            val soon = (start..rolled.lastIndex).firstOrNull { rolled[it] > rolled[start] + rolled.last() * 0.2f } ?: start
            val from = if (soon > start) start else start - 1
            val speed = ((rolled[soon] - rolled[from]) / (seen[soon] - seen[from]).coerceAtLeast(0.02)).coerceIn(5.0, 5000.0) * 1.1
            // Nothing is seen before the ball moves: that may be long after the last image of it lying still.
            val left = (seen[start] - rolled[start] / speed).coerceAtLeast(seen[start - 1])
            val steps = DoubleArray(DRAGS + kinds.size) { if (it < DRAGS) STEPS[it] else 0.3 }
            // On average, the drag has to be this many times that of the first ground.
            var heavy = 0.0
            var ground = 0
            for (i in 0 until count) {
                if (grounds[i] >= 0) ground = grounds[i]
                val until = if (i + 1 < count) changes[i + 1] else rolled.last()
                heavy += (until - changes[i]) / rolled.last() * exp(levels[0] - levels[ground])
            }
            // Several kinds of friction to start from: none leads everywhere.
            val best = doubleArrayOf(1.0, 5.0, 25.0).map { times ->
                val shape = expected.shape * times
                val x = percent / shape
                val drag = speed / rolled.last() * (1 - ln(1 + x) / x)
                val first = DoubleArray(steps.size) {
                    when (it) {
                        0 -> left
                        1 -> ln(speed)
                        2 -> ln(shape)
                        3 -> rebound
                        else -> ln(drag / heavy) + levels[0] - levels[it - DRAGS]
                    }
                }
                minimize(first, steps, 200 + 60 * kinds.size, ::cost)
            }.minByOrNull(::cost)!!.let { minimize(it, steps, 200 + 60 * kinds.size, ::cost) }
            return best.takeIf { error(it) <= 4.0 }
        }

        fun lessons(p: DoubleArray): List<PowerModel.Shot> {
            val error = error(p).toFloat()
            val speed = exp(p[1])
            val shape = exp(p[2])
            // The end was not seen: what happens at low speed is a guess.
            val unseen = (lastSpeed / speed).toFloat()
            // A few images after a wall are needed to see what it did.
            val wall = (1 until count).firstOrNull { grounds[it] < 0 }
            val told = wall != null && rolled.count { it > changes[wall] + 4f } >= 4
            return kinds.indices.mapNotNull { k ->
                // A ground tells little when the ball hardly slowed down on it.
                val doubt = hypot(0.05f + 0.4f * unseen + 0.03f * error, ((5 + 0.02 * speed) / lost[k].coerceAtLeast(1.0)).toFloat())
                if (doubt > 0.5f) return@mapNotNull null
                val law = RollLaw((shape * speed / percent / exp(p[DRAGS + k])).toFloat(), shape.toFloat())
                PowerModel.Shot(kinds[k], percent.toFloat(), speed.toFloat(), law, if (told && k == 0) p[3].toFloat() else null, doubt)
            }
        }

        /** Speed left after some distance, as a strength in percent; 0 when it does not get there. */
        fun speedAt(p: DoubleArray, distance: Double): Float {
            var speed = exp(p[1])
            val extra = exp(p[2]) * speed / percent
            var ground = 0
            for (i in changes.indices) {
                if (changes[i] >= distance) break
                if (trail.grounds[i] == null) speed *= p[3]
                else ground = kinds.indexOf(trail.grounds[i]).takeIf { it >= 0 } ?: ground
                val until = if (i < changes.lastIndex) minOf(distance, changes[i + 1].toDouble()) else distance
                val drag = exp(p[DRAGS + ground])
                if (moved(speed, extra, drag, ln(1 + speed / extra) / drag) < until - changes[i]) return 0f
                speed = slowed(speed, extra, drag, timeFor(until - changes[i], speed, extra, drag))
            }
            return (speed * percent / exp(p[1])).toFloat()
        }

        /** Frame pixels per second. */
        fun pixels(p: DoubleArray, speed: Float) = (speed * exp(p[1]) / percent).toFloat()

        private val computed = DoubleArray(rolled.size)
        private var lastSpeed = 0.0
        /** Speed lost on each ground. */
        private val lost = DoubleArray(kinds.size)

        /** Squared distance to the observations, in pixels, plus what is unlikely by itself. */
        fun cost(p: DoubleArray): Double {
            move(p)
            var sum = 0.0
            for (i in computed.indices) {
                val miss = abs(computed[i] - rolled[i])
                sum += if (miss < 3) miss * miss else 6 * miss - 9 // do not let a few bad points rule
            }
            fun unlikely(value: Double, usual: Double, spread: Double) = ((value - usual) / spread).let { it * it }
            sum += unlikely(p[2], ln(expected.shape.toDouble()), 0.8) + unlikely(p[3], rebound, 0.06)
            if (p[3] > 1.02) sum += 1e4 * (p[3] - 1.02)
            for (k in kinds.indices) {
                val usual = p[1] + p[2] - ln(percent) - levels[k]
                sum += unlikely(p[DRAGS + k], usual, if (power.learned(kinds[k]) > 0) 0.7 else 1.4)
            }
            return sum
        }

        fun error(p: DoubleArray): Double {
            move(p)
            return sqrt(computed.indices.sumOf { (computed[it] - rolled[it]).let { d -> d * d } } / computed.size)
        }

        /** Distance rolled at each observation. */
        private fun move(p: DoubleArray) {
            var speed = exp(p[1])
            val extra = exp(p[2]) * speed / percent
            var ground = 0
            var drag = exp(p[DRAGS])
            var from = p[0]
            var done = 0.0
            var next = 1
            lost.fill(0.0)
            for (i in seen.indices) {
                while (true) {
                    val stops = ln(1 + speed / extra) / drag
                    val t = (seen[i] - from).coerceIn(0.0, stops)
                    val here = done + moved(speed, extra, drag, t)
                    if (next >= count || here <= changes[next]) {
                        computed[i] = here
                        lastSpeed = slowed(speed, extra, drag, t)
                        break
                    }
                    // It met a wall or another ground on the way.
                    val hit = timeFor(changes[next] - done, speed, extra, drag).coerceAtMost(t)
                    val left = slowed(speed, extra, drag, hit).coerceAtLeast(1e-3)
                    lost[ground] += speed - left
                    from += hit
                    done = changes[next].toDouble()
                    if (grounds[next] < 0) speed = (p[3] * left).coerceAtLeast(1e-3)
                    else {
                        speed = left
                        ground = grounds[next]
                        drag = exp(p[DRAGS + ground])
                    }
                    next++
                }
            }
            lost[ground] += speed - lastSpeed
        }

        /** Distance rolled after some time, for a ball that slows down by `drag * (speed + extra)`. */
        private fun moved(speed: Double, extra: Double, drag: Double, time: Double) =
            (speed + extra) * (1 - exp(-drag * time)) / drag - extra * time

        private fun slowed(speed: Double, extra: Double, drag: Double, time: Double) =
            (speed + extra) * exp(-drag * time) - extra

        /** When the ball has rolled [length], supposing that it gets there. */
        private fun timeFor(length: Double, speed: Double, extra: Double, drag: Double): Double {
            var time = 0.0
            // The distance grows less and less: this always gets closer from below.
            repeat(12) { time += (length - moved(speed, extra, drag, time)) / slowed(speed, extra, drag, time).coerceAtLeast(1e-3) }
            return time
        }
    }

    private companion object {
        const val MOST_POINTS = 90
        /** The motion starts with the time, the speed, the shape and the rebound; then come the drags. */
        const val DRAGS = 4
        val STEPS = doubleArrayOf(0.02, 0.2, 0.5, 0.05)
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
