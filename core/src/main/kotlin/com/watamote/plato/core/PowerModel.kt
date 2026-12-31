package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * How a ball rolls. Friction is the sum of a part that grows with the speed and a constant part:
 * strong shots roll in proportion to their strength, weak ones much less.
 *
 * With x = strength / [shape], the distance is [level] * (x - ln(1 + x)).
 * @param level in frame pixels
 * @param shape strength, in percent, at which both parts of the friction are equal
 */
data class RollLaw(val level: Float, val shape: Float) {
    fun distance(percent: Float): Float {
        val x = percent / shape
        // The two terms nearly cancel out for a small x.
        return level * if (x < 0.01f) x * x / 2 else x - ln(1 + x)
    }

    /** How many percents the distance gains when the strength gains one percent of itself. */
    fun steepness(percent: Float): Float {
        val x = percent / shape
        return if (x < 0.01f) 2f else x * x / (1 + x) / (x - ln(1 + x))
    }
}

/**
 * How far the ball rolls for a given strength, per kind of ground. It starts from a guess that the
 * shots of the player soon replace. They all tell which speed a strength gives; those played on the
 * same ground also tell how the ball slows down there.
 */
class PowerModel private constructor(
    private val shots: MutableList<Shot>,
    private val belts: MutableList<Float>
) {
    constructor() : this(ArrayList(), ArrayList())

    /**
     * @param percent strength of the shot, as read on the screen
     * @param speed speed it started at, in frame pixels per second
     * @param law how it rolled, supposing that the speed is in proportion to the strength
     * @param rebound share of the speed kept on a wall, or null when the shot does not tell
     * @param doubt relative error to expect from [law]
     */
    class Shot(
        val ground: Ground, val percent: Float, val speed: Float, val law: RollLaw, val rebound: Float?,
        val doubt: Float
    )

    /** Strength = [slope] * speed - [offset]. */
    private class Launch(val slope: Float, val offset: Float) {
        fun speed(percent: Float) = (percent + offset) / slope
    }

    private var launch = launch()

    /** Speed of arrow carpets, as the strength of the shot that leaves at that speed. */
    val belt get() = exp((ln(DEFAULT_BELT) + belts.sumOf { ln(it).toDouble() }.toFloat()) / (belts.size + 1))

    /** The real speed of carpets is likely within this factor of [belt]. */
    val beltDoubt get() = if (belts.isEmpty()) 2.5f else 1.3f

    /** Share of its speed the ball keeps when it bounces: all of it, until shots say otherwise. */
    val rebound get() = median(shots.mapNotNull { it.rebound } + 1f)

    fun learnBelt(seen: Float) {
        belts.add(seen)
        if (belts.size > MAX_SHOTS) belts.removeAt(0)
    }

    fun learned(ground: Ground) = shots.count { it.ground == ground }

    /** Distance rolled at [percent], in frame pixels. */
    fun reach(ground: Ground, percent: Float): Float = average(ground, percent).first

    fun range(ground: Ground) = reach(ground, 100f)

    fun percentFor(ground: Ground, distance: Float): Float {
        var low = 1f
        var high = 100f
        if (reach(ground, high) <= distance) return high
        repeat(14) {
            val middle = (low + high) / 2
            if (reach(ground, middle) < distance) low = middle else high = middle
        }
        return high
    }

    /** Relative error to expect on the distance rolled at [percent]. */
    fun doubt(ground: Ground, percent: Float): Float {
        val strength = hypot(HAND, if (shots.isEmpty()) 0f else READING / sqrt(shots.size.toFloat()))
        val aim = law(ground).steepness(percent) * strength / percent
        return hypot(average(ground, percent).second, aim).coerceIn(0.05f, 0.6f)
    }

    /** The guess for a ground: also the shape to expect from the next shot. */
    fun law(ground: Ground): RollLaw {
        val known = shots.filter { it.ground == ground }.ifEmpty { shots }.takeLast(7).sortedBy { it.law.shape }
        val usual = known.getOrNull(known.size / 2) ?: return guess(ground)
        return RollLaw(usual.law.level * ratio(ground, usual.ground), usual.law.shape)
    }

    /** @return false when the shot is too far from anything plausible to be believed. */
    fun learn(shot: Shot): Boolean {
        val expected = guess(shot.ground).distance(shot.percent)
        if (abs(ln(shot.law.distance(shot.percent) / expected)) > ln(6f)) return false
        shots.add(shot)
        if (shots.size > MAX_SHOTS) shots.removeAt(0)
        launch = launch()
        return true
    }

    /** The line through the speeds seen, supposed to start near zero. */
    private fun launch(): Launch? {
        if (shots.isEmpty()) return null
        val start = 1f / (OFFSET_DOUBT * OFFSET_DOUBT)
        var slope = middle(FloatArray(shots.size) { shots[it].percent / shots[it].speed }, FloatArray(shots.size, ::trust))
        var offset = 0f
        repeat(5) {
            var svv = 0f
            var sv = 0f
            var sp = 0f
            var svp = 0f
            var n = 0f
            for ((i, s) in shots.withIndex()) {
                // A strength misread once must not spoil the others.
                val miss = (slope * s.speed - offset - s.percent) / (2 * READING)
                val w = trust(i) / (READING * READING) / (1 + miss * miss)
                svv += w * s.speed * s.speed
                sv += w * s.speed
                sp += w * s.percent
                svp += w * s.speed * s.percent
                n += w
            }
            val det = svv * (n + start) - sv * sv
            slope = (svp * (n + start) - sv * sp) / det
            offset = ((sv * svp - svv * sp) / det).coerceIn(-10f, 10f)
        }
        return Launch(slope, offset)
    }

    /** The strength that would have given the speed of [percent] if [s] had set the scale alone. */
    private fun onScaleOf(s: Shot, percent: Float): Float {
        val line = launch ?: return percent
        // Whatever the other shots say, this one was not read that wrong.
        val wrong = 1 + 3 * READING / s.percent
        val start = 2 * OFFSET_DOUBT
        return (line.speed(percent) * s.percent / s.speed)
            .coerceIn((percent - start).coerceAtLeast(0.2f) / wrong, (percent + start) * wrong)
    }

    /**
     * The distance according to every shot known, each counting as much as it can be trusted here,
     * and how sure that is (relative error).
     */
    private fun average(ground: Ground, percent: Float): Pair<Float, Float> {
        // First the guess, then the shots. In logarithms: errors are in proportion to the distance.
        val told = FloatArray(shots.size + 1)
        val weights = FloatArray(shots.size + 1)
        told[0] = ln(guess(ground).distance(percent))
        weights[0] = 1f / (GUESS_DOUBT * GUESS_DOUBT)
        for ((i, s) in shots.withIndex()) {
            val same = onScaleOf(s, percent)
            // What a shot says of much stronger ones was not seen.
            val beyond = 0.1f * ln(same / s.percent).coerceAtLeast(0f)
            val elsewhere = if (s.ground == ground) 0f else GROUND_DOUBT
            told[i + 1] = ln(s.law.distance(same) * ratio(ground, s.ground))
            weights[i + 1] = trust(i) / (s.doubt * s.doubt + beyond * beyond + elsewhere * elsewhere)
        }

        // A shot can be measured wrong: what most of them say counts, not the ones far from it.
        var result = middle(told, weights)
        var total = 0f
        var disagreement = 0f
        repeat(6) {
            total = 0f
            disagreement = 0f
            var sum = 0f
            for (i in told.indices) {
                val miss = (told[i] - result) * (told[i] - result) * weights[i]
                val w = weights[i] / (1 + miss / 6)
                total += w
                sum += w * told[i]
                disagreement += w / weights[i] * miss
            }
            result = sum / total
        }
        return exp(result) to sqrt((disagreement / told.size).coerceAtLeast(1f) / total)
    }

    /** The last shots count a bit more: they decide when two of them disagree. */
    private fun trust(shot: Int) = AGEING.pow(shots.lastIndex - shot)

    /** The value with as much weight below as above it. */
    private fun middle(values: FloatArray, weights: FloatArray): Float {
        val order = values.indices.sortedBy { values[it] }
        var left = weights.sum() / 2
        return values[order.first { left -= weights[it]; left <= 0f }]
    }

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
    }

    fun save(): String = shots.joinToString(";") {
        "${it.ground.name}/${it.percent}/${it.speed}/${it.law.level}/${it.law.shape}/${it.doubt}/${it.rebound ?: ""}"
    } + ";BELT/" + belts.joinToString("/")

    companion object {
        /**
         * 69 % rolled about 495 frame pixels on ice, and 8 % does much less than an eighth of that.
         * The other grounds were not measured yet, only assumed a bit slower.
         */
        private val GUESS = RollLaw(66.2f, 7f)
        private fun guess(ground: Ground) = RollLaw(GUESS.level * slowness(ground), GUESS.shape)
        private fun slowness(ground: Ground) = if (ground == Ground.ICE) 1f else 0.8f
        private fun ratio(ground: Ground, from: Ground) = slowness(ground) / slowness(from)

        const val DEFAULT_BELT = 7f // never measured yet
        private const val GUESS_DOUBT = 0.45f
        private const val GROUND_DOUBT = 0.25f
        /** How well a strength is read on the screen, in percent. */
        private const val READING = 1.2f
        /** How well a finger sets a strength, in percent. */
        private const val HAND = 1.2f
        private const val OFFSET_DOUBT = 4f
        private const val MAX_SHOTS = 30
        private const val AGEING = 0.94f

        fun load(saved: String): PowerModel {
            val model = PowerModel()
            for (part in saved.split(";")) {
                val fields = part.split("/")
                val numbers = fields.drop(1).map { it.toFloatOrNull()?.takeIf { n -> n > 0f && n < 1e6f } }
                if (fields[0] == "BELT") numbers.forEach { if (it != null) model.belts.add(it) }
                val ground = Ground.values().firstOrNull { it.name == fields[0] } ?: continue
                val needed = numbers.take(5).filterNotNull()
                if (needed.size < 5) continue
                val (percent, speed, level, shape, doubt) = needed
                model.shots.add(Shot(ground, percent, speed, RollLaw(level, shape), numbers.getOrNull(5), doubt))
            }
            model.launch = model.launch()
            return model
        }
    }
}
