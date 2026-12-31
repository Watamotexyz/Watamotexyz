package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * How far the ball rolls for a given strength, per kind of ground. It starts from a rough guess
 * measured on one real shot and corrects itself with every shot the player makes.
 *
 * log(distance) = a + n * log(strength / 50 %), fitted by least squares with the guess as prior.
 */
class PowerModel private constructor(
    private val shots: MutableMap<Ground, MutableList<Pair<Float, Float>>>,
    private val belts: MutableList<Float>
) {
    constructor() : this(HashMap(), ArrayList())

    /**
     * How fast arrow carpets go: the distance they move while the speed of the ball drops to
     * 37 % (one time constant of the friction). Average of what was seen, the first guess included.
     */
    val belt get() = exp((ln(DEFAULT_BELT) + belts.sumOf { ln(it).toDouble() }.toFloat()) / (belts.size + 1))

    /** The real speed of carpets is likely within this factor of [belt]. */
    val beltDoubt get() = if (belts.isEmpty()) 2.5f else 1.3f

    /** Relative error to expect on the distance rolled. */
    fun strengthDoubt(ground: Ground) = when (learned(ground)) {
        0 -> 0.22f
        1, 2 -> 0.14f
        else -> 0.1f
    }

    fun learnBelt(seen: Float) {
        belts.add(seen)
        if (belts.size > MAX_SHOTS) belts.removeAt(0)
    }

    fun learned(ground: Ground) = shots[ground]?.size ?: 0

    /** Distance rolled at [percent], in frame pixels. */
    fun reach(ground: Ground, percent: Float): Float {
        val (a, n) = fit(ground)
        return exp(a + n * ln(percent / 50f))
    }

    fun range(ground: Ground) = reach(ground, 100f)

    fun percentFor(ground: Ground, distance: Float): Float {
        val (a, n) = fit(ground)
        return (50f * exp((ln(distance) - a) / n)).coerceIn(3f, 100f)
    }

    /** @return false when the shot is too far from what is known to be believed. */
    fun learn(ground: Ground, percent: Float, distance: Float): Boolean {
        if (percent < 4f || distance < 20f) return false
        if (abs(ln(distance / reach(ground, percent))) > 0.8f) return false
        val list = shots.getOrPut(ground) { ArrayList() }
        list.add(percent to distance)
        if (list.size > MAX_SHOTS) list.removeAt(0)
        return true
    }

    private fun fit(ground: Ground): Pair<Float, Float> {
        val level = defaultLevel(ground)
        // A ground never played on borrows what was learned on the others.
        val known = if (learned(ground) > 0) listOf(ground) else shots.keys.toList()
        var s1 = NOISE / (LEVEL_DOUBT * LEVEL_DOUBT)
        var sx = 0f
        var sxx = NOISE / (SLOPE_DOUBT * SLOPE_DOUBT)
        var sy = s1 * level
        var sxy = sxx * DEFAULT_SLOPE
        for (g in known) for ((percent, distance) in shots.getValue(g)) {
            val x = ln(percent / 50f)
            val y = ln(distance) + level - defaultLevel(g)
            s1 += 1f
            sx += x
            sxx += x * x
            sy += y
            sxy += x * y
        }
        val det = s1 * sxx - sx * sx
        val slope = ((s1 * sxy - sx * sy) / det).coerceIn(0.6f, 2.2f)
        return (sy - slope * sx) / s1 to slope
    }

    fun save(): String = shots.entries.joinToString(";") { (ground, list) ->
        ground.name + ":" + list.joinToString(",") { "${it.first}/${it.second}" }
    } + ";BELT:" + belts.joinToString(",")

    companion object {
        /**
         * 69 % rolled about 495 frame pixels on ice, nothing lost on rebounds. The other grounds
         * were not measured yet, only assumed a bit slower.
         */
        private fun defaultLevel(ground: Ground) =
            ln(495f * 50f / 69f * if (ground == Ground.ICE) 1f else 0.8f)

        private const val DEFAULT_SLOPE = 1f
        const val DEFAULT_BELT = 50f // never measured yet
        private const val NOISE = 0.01f // variance of one observation, about 10 %
        private const val LEVEL_DOUBT = 0.4f
        private const val SLOPE_DOUBT = 0.25f
        private const val MAX_SHOTS = 30

        fun load(saved: String): PowerModel {
            val shots = HashMap<Ground, MutableList<Pair<Float, Float>>>()
            val belts = ArrayList<Float>()
            for (part in saved.split(";")) {
                if (part.startsWith("BELT:")) {
                    part.substringAfter(":").split(",").mapNotNullTo(belts) { it.toFloatOrNull()?.takeIf { b -> b > 0f } }
                }
                val ground = Ground.values().firstOrNull { it.name == part.substringBefore(":") } ?: continue
                shots[ground] = part.substringAfter(":").split(",").mapNotNull { item ->
                    val p = item.substringBefore("/").toFloatOrNull()
                    val d = item.substringAfter("/").toFloatOrNull()
                    if (p != null && d != null && p > 0f && d > 0f) p to d else null
                }.toMutableList()
            }
            return PowerModel(shots, belts)
        }
    }
}
