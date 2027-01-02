package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Where to throw.
 * @param at where the middle of the ball has to be when it gets to the first row of pins, in the lengths of [BowlingLane]
 * @param fallen how many pins fall, on average
 * @param all how likely it is that all of them do
 * @param first the pin that the ball touches first, or -1
 */
class BowlingThrow(val at: Float, val fallen: Float, val all: Float, val first: Int)

/**
 * Throws many balls and looks at what falls. How heavy or hard things are in the game is not known:
 * each time it is a bit different, and the best line is the one that works for most of them.
 */
object BowlingSolver {
    private class World(random: Random) {
        private fun Random.between(a: Float, b: Float) = a + (b - a) * nextFloat()
        val ball = Bowling.BALL * random.between(0.92f, 1.06f)
        val pin = Bowling.PIN * random.between(0.75f, 1.05f)
        /** Mass of the ball, when the one of a pin is 1. */
        val mass = random.between(2.5f, 6f)
        val bounce = random.between(0.45f, 0.85f)
        /** Speed that a pin needs to fall, when the one of the ball is 1. */
        val stands = random.between(0.02f, 0.15f)
        /** Speed that it loses in the time that the ball takes for one width of the lane. */
        val drag = random.between(0.3f, 1f)
        /** How much bigger it is when it lies. */
        val lying = random.between(1f, 1.5f)
        val seed = random.nextInt()
    }

    private val worlds = Random(5).let { random -> List(36) { World(random) } }
    private const val REACH = 0.56f
    private const val STEPS = 112
    /** How far from the line people throw, on average. */
    private const val SPREAD = 0.014f

    private fun at(i: Int) = -REACH + 2 * REACH * i / STEPS

    private val lock = Any()
    private val known = object : LinkedHashMap<List<Pt>, BowlingThrow>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Pt>, BowlingThrow>) = size > 40
    }

    /**
     * @param from where the ball starts, in the lengths of [BowlingLane]
     * @param isLast whether there is no other ball for these pins
     */
    fun advise(pins: Map<Int, Pt>, from: Pt, isLast: Boolean): BowlingThrow? {
        if (pins.isEmpty()) return null
        return solve(pins, Pt((from.x * 50).roundToInt() / 50f, Bowling.START.y), isLast)
    }

    private fun solve(pins: Map<Int, Pt>, from: Pt, isLast: Boolean): BowlingThrow {
        val numbers = pins.keys.sorted()
        val places = numbers.map { pins.getValue(it) }
        val key = places + from + Pt(if (isLast) 1f else 0f, 0f)
        synchronized(lock) { known[key] }?.let { return it }
        val results = Parallel.map(STEPS + 1) { i ->
            var fallen = 0
            var all = 0
            for (w in worlds) {
                val n = run(w, places, from, at(i))
                fallen += n
                if (n == places.size) all++
            }
            fallen / worlds.size.toFloat() to all / worlds.size.toFloat()
        }
        // All of them: this gives the points of the next ball again.
        val value = results.map { (fallen, all) -> fallen + (if (isLast) 5f else 7f) * all }
        val smooth = List(STEPS + 1) { i -> mean(value, i) }
        val best = smooth.indices.maxByOrNull { smooth[it] - 0.001f * abs(at(it)) }!!
        val fallen = mean(results.map { it.first }, best)
        val all = mean(results.map { it.second }, best)
        return BowlingThrow(at(best), fallen, all, first(places, from, at(best)).let { if (it < 0) -1 else numbers[it] })
            .also { synchronized(lock) { known[key] = it } }
    }

    private fun mean(values: List<Float>, i: Int): Float {
        var sum = 0f
        var weights = 0f
        for (d in -6..6) {
            val far = d * 2 * REACH / STEPS / SPREAD
            val weight = exp(-far * far / 2)
            // Next to the last place is the gutter.
            sum += weight * values.getOrElse(i + d) { 0f }
            weights += weight
        }
        return sum / weights
    }

    /** Which pin the ball touches first when nothing moves. */
    private fun first(pins: List<Pt>, from: Pt, at: Float): Int {
        val length = Bowling.LENGTH - from.y
        val dx = (at - from.x) / length
        val norm = sqrt(1 + dx * dx)
        return pins.indices.filter { i -> abs(pins[i].x - from.x - dx * (pins[i].y - from.y)) / norm < Bowling.BALL + Bowling.PIN * 0.9f }
            .minByOrNull { pins[it].y } ?: -1
    }

    /** One throw. @return how many pins fall */
    private fun run(w: World, pins: List<Pt>, from: Pt, at: Float): Int {
        val n = pins.size + 1
        val x = FloatArray(n)
        val y = FloatArray(n)
        val vx = FloatArray(n)
        val vy = FloatArray(n)
        val r = FloatArray(n)
        val isDown = BooleanArray(n)
        val slant = (at - from.x) / (Bowling.LENGTH - from.y)
        val norm = sqrt(1 + slant * slant)
        // The ball is the last one. Nothing happens before it is near the pins.
        val b = n - 1
        y[b] = Bowling.LENGTH - 0.2f
        x[b] = from.x + slant * (y[b] - from.y)
        if (abs(x[b]) > 0.5f) return 0
        vx[b] = slant / norm
        vy[b] = 1 / norm
        r[b] = w.ball
        // Nobody puts them down exactly.
        val random = Random(w.seed)
        for (i in 0 until b) {
            x[i] = pins[i].x + 0.003f * (random.nextFloat() - 0.5f)
            y[i] = pins[i].y + 0.003f * (random.nextFloat() - 0.5f)
            r[i] = w.pin
        }
        var fallen = 0
        var time = 0f
        while (time < LONGEST) {
            var fastest = 0f
            for (i in 0 until n) fastest = maxOf(fastest, abs(vx[i]) + abs(vy[i]))
            if (fastest < 0.03f) break
            val dt = (0.018f / fastest).coerceAtMost(0.05f)
            time += dt
            for (i in 0 until n) {
                if (vx[i] == 0f && vy[i] == 0f) continue
                x[i] += vx[i] * dt
                y[i] += vy[i] * dt
                if (i == b) continue
                val speed = hypot(vx[i], vy[i])
                val slower = (1 - w.drag * dt / speed).coerceAtLeast(0f)
                vx[i] *= slower
                vy[i] *= slower
                // What leaves the lane is gone. The walls next to the gutters are soft.
                if (abs(x[i]) > 0.75f) {
                    vx[i] = 0f
                    vy[i] = 0f
                    x[i] = 100f + 2 * i
                }
            }
            for (i in 0 until n) for (j in i + 1 until n) {
                if (vx[i] == 0f && vy[i] == 0f && vx[j] == 0f && vy[j] == 0f) continue
                val dx = x[j] - x[i]
                val dy = y[j] - y[i]
                val near = r[i] + r[j]
                val far = dx * dx + dy * dy
                if (far >= near * near || far == 0f) continue
                val d = sqrt(far)
                val nx = dx / d
                val ny = dy / d
                val closing = (vx[i] - vx[j]) * nx + (vy[i] - vy[j]) * ny
                if (closing <= 0) continue
                val mi = 1f
                val mj = if (j == b) w.mass else 1f
                val push = (1 + w.bounce) * closing * mi * mj / (mi + mj)
                vx[i] -= push / mi * nx
                vy[i] -= push / mi * ny
                vx[j] += push / mj * nx
                vy[j] += push / mj * ny
                for (k in intArrayOf(i, j)) if (k != b && !isDown[k] && hypot(vx[k], vy[k]) > w.stands) {
                    isDown[k] = true
                    r[k] *= w.lying
                    fallen++
                }
            }
            if (y[b] > Bowling.LENGTH + 1.4f || abs(x[b]) > 0.6f) {
                vx[b] = 0f
                vy[b] = 0f
                x[b] = 90f
            }
        }
        return fallen
    }

    private const val LONGEST = 4f
}

/** Where a ball gets to, from where it was seen on its way there. */
class BowlingWay {
    private val seen = ArrayList<Pair<Float, Float>>()

    /** @param time in milliseconds, and how far it is [off] the middle */
    fun add(time: Long, off: Float) {
        seen.add(time.toFloat() to off)
    }

    fun clear() = seen.clear()

    /** It rolls straight until it touches something. Null when it was not seen long enough. */
    fun end(): Float? {
        var most = 0
        var end: Float? = null
        for (i in seen.indices) for (j in i + 3 until seen.size) {
            val (t0, x0) = seen[i]
            val (t1, x1) = seen[j]
            if (t1 - t0 < SHORTEST) continue
            fun at(t: Float) = x0 + (x1 - x0) * (t - t0) / (t1 - t0)
            val good = seen.filter { (t, x) -> abs(at(t) - x) < 0.02f }
            if (good.size > most) {
                most = good.size
                end = at(good.last().first)
            }
        }
        return end.takeIf { most >= 5 && most * 2 > seen.size }
    }

    private companion object {
        const val SHORTEST = 300f
    }
}

/**
 * Learns how the balls really roll: where each one was meant to go, and where it went. People are
 * not exact, so one throw does not change much.
 */
class BowlingMemory {
    private val throws = ArrayList<Pair<Float, Float>>()

    /** @param aimed where the line led to, and where the ball [went], both at the first row of pins */
    fun add(aimed: Float, went: Float) {
        if (abs(went - aimed) > 0.35f) return
        throws.add(aimed to went)
        if (throws.size > 20) throws.removeAt(0)
    }

    /** Where the line has to lead to, for a ball that goes to [wanted]. */
    fun aim(wanted: Float): Float {
        // went = aimed * (1 + a) + b, where a and b are small unless the throws say something else.
        var xx = TRUST_SLOPE
        var x = 0f
        var n = TRUST
        var xe = 0f
        var e = 0f
        for ((aimed, went) in throws) {
            xx += aimed * aimed
            x += aimed
            n++
            xe += aimed * (went - aimed)
            e += went - aimed
        }
        val d = xx * n - x * x
        val a = ((xe * n - e * x) / d).coerceIn(-0.5f, 1f)
        val b = (e - a * x) / n
        return ((wanted - b) / (1 + a)).coerceIn(wanted - 0.2f, wanted + 0.2f).coerceIn(-0.5f, 0.5f)
    }

    private companion object {
        /** How many throws it takes to believe them as much as the line. */
        const val TRUST = 1.5f
        const val TRUST_SLOPE = 0.12f
    }
}
