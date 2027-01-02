package com.watamote.plato.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

/** Whole games between the advice and a player who always takes the easiest shot. Both hands shake as much. */
class PoolGamesTest {
    private val shake = (System.getProperty("plato.pool.shake").orEmpty().toFloatOrNull() ?: 0.3f) * PI.toFloat() / 180

    @Test
    fun winsEightBall() = play(PoolMode.EIGHT, 8)

    // One lucky shot can end it: it takes more games to tell who is better.
    @Test
    fun winsNineBall() = play(PoolMode.NINE, 24)

    /** Long enough for the advice not to depend on what else the computer does. */
    private val millis = (System.getProperty("plato.pool.millis").orEmpty().toLongOrNull() ?: 2000)
    private var truth = PoolPhysics()
    private var learner = PoolLearner()
    private val stats = java.util.TreeMap<String, FloatArray>()

    private fun play(mode: PoolMode, usual: Int) {
        val games = System.getProperty("plato.pool.games").orEmpty().toIntOrNull() ?: usual
        val start = System.nanoTime()
        var won = 0
        val shots = IntArray(2)
        val pots = IntArray(2)
        val fouls = IntArray(2)
        var spent = 0L
        for (g in 0 until games) {
            val random = Random(g * 31L + 7)
            // How the balls really roll, which the advice has to find out.
            if (g % 4 == 0) {
                truth = PoolPhysics(3500f + 3500 * random.nextFloat(), 0.65f + 0.25f * random.nextFloat(), 0.92f + 0.06f * random.nextFloat(), random.nextFloat())
                learner = PoolLearner()
            }
            val result = game(mode, g % 2, random) { player, potted, foul, nanos ->
                shots[player]++
                if (potted) pots[player]++
                if (foul) fouls[player]++
                if (player == 0) spent += nanos
            }
            if (result == 0) won++
        }
        println("$mode: $won of $games won in ${(System.nanoTime() - start) / 1e9} s; pockets ${pots[0]} of ${shots[0]} against ${pots[1]} of ${shots[1]}, fouls ${fouls[0]} and ${fouls[1]}, ${spent / 1e6 / shots[0]} ms for each advice")
        if (System.getProperty("plato.show") != null) for ((k, s) in stats) println("  $k: ${s[0].toInt()} times, told %.2f, was %.2f".format(s[1] / s[0], s[2] / s[0]))
        assertTrue(won > games / 2)
    }

    /** @return the winner: 0 for the advice */
    private fun game(mode: PoolMode, first: Int, random: Random, tell: (Int, Boolean, Boolean, Long) -> Unit): Int {
        var solver = PoolSolver(learner.physics, learner.doubt)
        val simulator = PoolSimulator()
        var balls = rack(mode, random)
        var rules = PoolRules(mode)
        var player = first
        var inHand = true
        var breaking = true
        repeat(200) {
            val start = System.nanoTime()
            var told: PoolAdvice? = null
            val (from, angle, power) = if (player == 0) {
                val a = solver.solve(balls, rules, inHand, breaking, Budget.ofMillis(millis))!!
                told = a
                Triple(balls.copy().apply { put(0, a.cue.x, a.cue.y) }, a.angle, a.power)
            } else easiest(solver, balls, rules, inHand, breaking, random)
            val spent = System.nanoTime() - start
            val played = angle + shake * random.nextGaussian().toFloat()
            val pulled = (power * (1 + 0.05f * random.nextGaussian().toFloat())).coerceAtMost(1f)
            val shot = simulator.play(from, played, pulled, truth, PoolShot())
            if (player == 0) {
                learner.learn(PoolLesson(from, played, pulled, shot.balls.copy()))
                solver = PoolSolver(learner.physics, learner.doubt)
            }
            val verdict = rules.judge(shot, from.present, breaking)
            told?.let { stats.getOrPut("${it.kind} ${if (it.ball > 0) (it.chance * 5).toInt() else -1}") { FloatArray(3) }.let { s -> s[0]++; s[1] += it.chance; if (shot.isPotted(it.ball) && it.ball > 0 && !shot.scratch) s[2]++ } }
            tell(player, verdict.end == PoolRules.End.AGAIN || verdict.end == PoolRules.End.WON, verdict.inHand, spent)
            when (verdict.end) {
                PoolRules.End.WON -> return player
                PoolRules.End.LOST -> return 1 - player
                PoolRules.End.PASS -> player = 1 - player
                PoolRules.End.AGAIN -> Unit
            }
            rules = verdict.rules
            inHand = verdict.inHand
            balls = shot.balls
            // The balls that decide the game come back after a break or a foul.
            val last = if (mode == PoolMode.NINE) 9 else 8
            if (last !in balls) for (y in generateSequence(221f) { it - 3 }) if (balls.isFree(PoolTable.WIDTH / 2, y)) {
                balls.put(last, PoolTable.WIDTH / 2, y)
                break
            }
            breaking = false
        }
        return 1 - player
    }

    private fun rack(mode: PoolMode, random: Random) = PoolTableTest.rack().apply {
        if (mode == PoolMode.NINE) {
            present = 1
            val order = listOf(listOf(2), listOf(3, 4), listOf(5, 9, 6), listOf(7, 8), listOf(1))
            order.forEachIndexed { row, numbers ->
                numbers.forEachIndexed { k, b -> put(b, 221f + (k - (numbers.size - 1) / 2f) * 27.3f, 128.5f + row * 23.7f) }
            }
        }
        for (b in 1..15) {
            x[b] += 0.2f * random.nextFloat()
            y[b] += 0.2f * random.nextFloat()
        }
    }

    private fun easiest(solver: PoolSolver, balls: PoolBalls, rules: PoolRules, inHand: Boolean, breaking: Boolean, random: Random): Triple<PoolBalls, Float, Float> {
        if (breaking) return Triple(balls, atan2(balls.y[9] - balls.y[0], balls.x[9] - balls.x[0]).takeIf { rules.mode == PoolMode.EIGHT } ?: (-PI.toFloat() / 2), 1f)
        val places = if (!inHand) listOf(balls) else List(300) {
            balls.copy().apply { put(0, 20 + random.nextFloat() * 400, 20 + random.nextFloat() * 840) }
        }.filter { it.isFree(it.x[0], it.y[0], except = 0) }
        val best = places.flatMap { from -> solver.sights(from, rules).map { from to it } }.maxByOrNull { (_, s) -> solver.chance(s.half, s.run, 0.005f) }
        if (best != null) return Triple(best.first, best.second.angle, (solver.least(best.second) * 1.4f).coerceAtMost(1f))
        val from = places.first()
        val near = (1..15).filter { rules.targets(from.present) shr it and 1 != 0 }.minBy { (from.x[it] - from.x[0]).let { d -> d * d } + (from.y[it] - from.y[0]).let { d -> d * d } }
        return Triple(from, atan2(from.y[near] - from.y[0], from.x[near] - from.x[0]), sqrt(0.2f))
    }
}
