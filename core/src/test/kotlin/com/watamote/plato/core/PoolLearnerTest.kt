package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.hypot

class PoolLearnerTest {
    private val simulator = PoolSimulator()

    private fun table(random: Random, count: Int) = PoolBalls().apply {
        for (b in 0..count) while (b !in this) {
            val x = 20 + random.nextFloat() * 400
            val y = 20 + random.nextFloat() * 840
            if (isFree(x, y)) put(b, x, y)
        }
    }

    /** How far from the truth the cue ball is expected, in units of the table. */
    private fun error(told: PoolPhysics, truth: PoolPhysics): Float {
        val random = Random(99)
        return (0 until 200).map {
            val balls = table(random, 4)
            val angle = random.nextFloat() * 2 * PI.toFloat()
            val power = 0.2f + 0.4f * random.nextFloat()
            val a = simulator.play(balls, angle, power, told, PoolShot()).balls
            val b = simulator.play(balls, angle, power, truth, PoolShot()).balls
            hypot(a.x[0] - b.x[0], a.y[0] - b.y[0])
        }.sorted()[100]
    }

    @Test
    fun findsOutHowTheBallsRoll() {
        val random = Random(5)
        for (truth in listOf(
            PoolPhysics(3000f, 0.7f, 0.94f, 0f), PoolPhysics(8000f, 0.85f, 0.96f, 1f), PoolPhysics(5500f, 0.6f, 0.95f, 0.5f, 1.4f)
        )) {
            val learner = PoolLearner()
            val at = ArrayList<String>()
            var took = 0L
            for (i in 1..10) {
                val balls = table(random, 8)
                val angle = random.nextFloat() * 2 * PI.toFloat()
                val power = 0.25f + 0.6f * random.nextFloat()
                // What we read is not exact either.
                val after = simulator.play(balls, angle + 0.001f * random.nextGaussian().toFloat(), power * (1 + 0.01f * random.nextGaussian().toFloat()), truth, PoolShot()).balls.copy()
                val start = System.nanoTime()
                learner.learn(PoolLesson(balls, angle, power, after))
                took = System.nanoTime() - start
                if (i in listOf(1, 3, 6, 10)) at.add("$i shots: %.0f".format(error(learner.physics, truth)))
            }
            println("$truth\n  error ${error(PoolPhysics(), truth)} at first, $at, ${learner.physics}, doubt ${learner.doubt}, last in ${took / 1e6} ms")
            assertTrue(error(learner.physics, truth) < 0.5f * error(PoolPhysics(), truth))
            val again = PoolLearner(learner.save())
            assertEquals(learner.count, again.count)
            assertEquals(learner.physics.reach, again.physics.reach, 0.1f * learner.physics.reach)
        }
        assertEquals(0, PoolLearner("nonsense").count)
    }
}
