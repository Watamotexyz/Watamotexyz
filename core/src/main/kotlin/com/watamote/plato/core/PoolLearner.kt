package com.watamote.plato.core

import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A shot that was watched: the balls before it, where and how strong it was played, the balls after it. */
class PoolLesson(val before: PoolBalls, val angle: Float, val power: Float, val after: PoolBalls)

/**
 * Finds out how the balls of Plato move: the [PoolPhysics] that best explain where the balls went in
 * the last shots. One shot says little, as a small error grows with each contact.
 */
class PoolLearner(saved: String = "") {
    private val lessons = ArrayList<PoolLesson>()
    private val simulator = PoolSimulator()
    private val shot = PoolShot()

    @Volatile var physics = PoolPhysics()
        private set

    /** How little is known: 1 at first, close to 0 when several shots went as expected. */
    @Volatile var doubt = 1f
        private set

    val count get() = lessons.size

    init {
        runCatching {
            saved.split('\n').filter { it.isNotBlank() }.forEach { lessons.add(load(it)) }
        }.onFailure { lessons.clear() }
        fit()
    }

    /** It takes a moment: not for the thread that follows the game. */
    fun learn(lesson: PoolLesson) {
        lessons.add(lesson)
        if (lessons.size > MOST) lessons.removeAt(0)
        fit()
    }

    private fun fit() {
        if (lessons.isEmpty()) return
        var best = PoolPhysics()
        var least = Float.MAX_VALUE
        fun tryOut(p: PoolPhysics): Boolean {
            val m = misfit(p)
            if (m >= least) return false
            least = m
            best = p
            return true
        }
        for (reach in REACHES) for (curve in CURVES) for (cushion in CUSHIONS) for (follow in FOLLOWS) tryOut(PoolPhysics(reach, cushion, 0.95f, follow, curve))
        for (step in listOf(1f, 0.5f, 0.25f, 0.12f)) {
            var rounds = 0
            do {
                val from = best
                val moved = listOf(
                    from.copy(reach = from.reach * (1 + 0.15f * step)), from.copy(reach = from.reach / (1 + 0.15f * step)),
                    from.copy(curve = from.curve * (1 + 0.15f * step)), from.copy(curve = from.curve / (1 + 0.15f * step)),
                    from.copy(cushion = min(0.97f, from.cushion + 0.06f * step)), from.copy(cushion = max(0.4f, from.cushion - 0.06f * step)),
                    from.copy(follow = min(1f, from.follow + 0.2f * step)), from.copy(follow = max(0f, from.follow - 0.2f * step)),
                    from.copy(bounce = min(1f, from.bounce + 0.03f * step)), from.copy(bounce = max(0.8f, from.bounce - 0.03f * step))
                ).count { tryOut(it) } > 0
            } while (moved && rounds++ < 6)
        }
        physics = best
        val understood = lessons.count { error(it, best) < 0.3f }
        doubt = (1 - 0.1f * understood).coerceIn(0.2f, 1f)
    }

    /** Lower is better. What is unlikely costs a little: it takes more than one shot to believe it. */
    private fun misfit(p: PoolPhysics): Float {
        var sum = 0.25f * ln(p.reach / 5000).let { it * it } + 0.5f * ln(p.curve).let { it * it } + (p.cushion - 0.78f).let { it * it } + 0.05f * p.follow * p.follow + 2 * (p.bounce - 0.95f).let { it * it }
        for (l in lessons) {
            sum += error(l, p)
            if (sum > 1e6f) break
        }
        return sum
    }

    /** From 0, when every ball stops where it did, to 1. */
    private fun error(l: PoolLesson, p: PoolPhysics): Float {
        simulator.play(l.before, l.angle, l.power, p, shot)
        var sum = 0f
        var weight = 0f
        for (b in 0 until PoolTable.BALLS) {
            if (b !in l.before) continue
            val moved = b !in l.after || b !in shot.balls || hypot(l.after.x[b] - l.before.x[b], l.after.y[b] - l.before.y[b]) > 2 ||
                hypot(shot.balls.x[b] - l.before.x[b], shot.balls.y[b] - l.before.y[b]) > 2
            if (!moved) continue
            val w = if (b == 0) 2f else 1f
            weight += w
            sum += w * when {
                b in l.after != b in shot.balls -> 1f
                b !in l.after -> 0f
                else -> min(1f, hypot(l.after.x[b] - shot.balls.x[b], l.after.y[b] - shot.balls.y[b]) / FAR)
            }
        }
        return if (weight == 0f) 1f else sum / weight
    }

    fun save() = lessons.joinToString("\n") { l ->
        fun text(balls: PoolBalls) = (0 until PoolTable.BALLS).filter { it in balls }.joinToString(",") { "$it:${(balls.x[it] * 10).roundToInt()}:${(balls.y[it] * 10).roundToInt()}" }
        "${l.angle};${l.power};${text(l.before)};${text(l.after)}"
    }

    private fun load(line: String): PoolLesson {
        fun balls(text: String) = PoolBalls().apply {
            for (ball in text.split(',')) if (ball.isNotEmpty()) ball.split(':').let { (b, x, y) -> put(b.toInt(), x.toInt() / 10f, y.toInt() / 10f) }
        }
        val (angle, power, before, after) = line.split(';')
        return PoolLesson(balls(before), angle.toFloat(), power.toFloat(), balls(after))
    }

    private companion object {
        const val MOST = 12
        /** From that distance on, a ball is somewhere else. */
        const val FAR = 90f
        val REACHES = floatArrayOf(2000f, 2800f, 3900f, 5000f, 6500f, 8500f, 12000f)
        val CURVES = floatArrayOf(0.75f, 1f, 1.35f)
        val CUSHIONS = floatArrayOf(0.66f, 0.8f, 0.92f)
        val FOLLOWS = floatArrayOf(0f, 0.5f, 1f)
    }
}
