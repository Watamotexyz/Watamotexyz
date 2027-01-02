package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sin

class PoolTableTest {
    private val plain = PoolPhysics(reach = 5000f, cushion = 0.8f, bounce = 1f, follow = 0f)
    private val simulator = PoolSimulator()

    private fun play(balls: PoolBalls, angle: Float, power: Float, physics: PoolPhysics = plain) =
        simulator.play(balls, angle, power, physics, PoolShot().apply { paths = Array(PoolTable.BALLS) { ArrayList() } })

    private fun balls(vararg at: Triple<Int, Float, Float>) = PoolBalls().apply { at.forEach { (b, x, y) -> put(b, x, y) } }

    @Test
    fun rollsAsFarAsThePowerSays() {
        val shot = play(balls(Triple(0, 220f, 800f)), -PI.toFloat() / 2, 0.3f)
        assertEquals(800f - 0.09f * 5000, shot.balls.y[0], 3f)
        assertEquals(220f, shot.balls.x[0], 0.01f)
    }

    @Test
    fun aFullHitStopsTheCueBallAndSendsTheOtherAsFar() {
        val shot = play(balls(Triple(0, 220f, 800f), Triple(1, 220f, 600f)), -PI.toFloat() / 2, 0.3f)
        assertEquals(1, shot.first)
        assertEquals(600f + 2 * PoolTable.RADIUS, shot.balls.y[0], 1f)
        assertEquals(600f - (450 - (200 - 2 * PoolTable.RADIUS)), shot.balls.y[1], 4f)
    }

    @Test
    fun withoutFollowTheBallsPartAtARightAngle() {
        for (cut in listOf(0.2f, 0.6f, 1f)) {
            val off = 2 * PoolTable.RADIUS * sin(cut)
            val shot = play(balls(Triple(0, 220f - off, 700f), Triple(1, 220f, 500f)), -PI.toFloat() / 2, 0.3f)
            val cue = atan2(shot.balls.y[0] - shot.hitY, shot.balls.x[0] - shot.hitX)
            val ball = atan2(shot.balls.y[1] - 500, shot.balls.x[1] - 220)
            assertEquals(PI.toFloat() / 2, abs(turnFrom(cue, ball)), 0.02f)
            assertEquals(cut, turnFrom(-PI.toFloat() / 2, ball), 0.01f)
        }
    }

    @Test
    fun withFollowTheCueBallBendsForward() {
        val off = 2 * PoolTable.RADIUS * sin(0.6f)
        fun end(follow: Float) = play(balls(Triple(0, 220f - off, 700f), Triple(1, 220f, 500f)), -PI.toFloat() / 2, 0.3f, plain.copy(follow = follow)).balls.y[0]
        assertTrue(end(1f) < end(0.5f) - 10)
        assertTrue(end(0.5f) < end(0f) - 10)
    }

    @Test
    fun comesBackFromACushionWithLessSpeed() {
        // Straight: 100 to the cushion, then the square of what the cushion gives back.
        val shot = play(balls(Triple(0, 220f, PoolTable.RADIUS + 100)), -PI.toFloat() / 2, 0.3f)
        assertEquals(PoolTable.RADIUS + (450 - 100) * 0.64f, shot.balls.y[0], 3f)
        assertEquals(1, shot.cushions[0])
        // At an angle, the speed along the cushion does not change.
        val slanted = play(balls(Triple(0, 250f, 200f)), atan2(-1f, 0.5f), 0.25f)
        val turn = slanted.paths!![0][1]
        val end = slanted.balls
        assertEquals(PoolTable.RADIUS, turn.y, 0.1f)
        assertEquals(0.5f / 0.8f, (end.x[0] - turn.x) / (end.y[0] - turn.y), 0.01f)
    }

    @Test
    fun noSpeedAppearsFromNothing() {
        val rack = rack()
        repeat(40) { i ->
            val shot = play(rack, -PI.toFloat() / 2 + (i - 20) * 0.01f, 1f, PoolPhysics(follow = i / 40f))
            for (b in 0 until PoolTable.BALLS) if (b in shot.balls) {
                assertTrue("ball $b left the table: ${shot.balls.x[b]} ${shot.balls.y[b]}", PoolTable.isInside(shot.balls.x[b], shot.balls.y[b]) || nearPocket(shot.balls.x[b], shot.balls.y[b]))
                for (c in 0 until b) if (c in shot.balls) {
                    assertTrue(hypot(shot.balls.x[b] - shot.balls.x[c], shot.balls.y[b] - shot.balls.y[c]) > 2 * PoolTable.RADIUS - 0.3f)
                }
            }
        }
    }

    private fun nearPocket(x: Float, y: Float) = PoolTable.pockets.any { hypot(it.x - x, it.y - y) < 60 }

    @Test
    fun fallsInEachPocket() {
        for (p in PoolTable.pockets) {
            val from = balls(Triple(0, PoolTable.WIDTH / 2, PoolTable.HEIGHT / 2 + 1))
            val shot = play(from, atan2(p.y - from.y[0], p.x - from.x[0]), 0.6f)
            assertTrue(shot.scratch)
            assertEquals(p, PoolTable.pockets[shot.pocket[0]])
            assertFalse(play(from, atan2(p.y - from.y[0], p.x - from.x[0]) + 0.1f, 0.33f).scratch)
        }
        // Along a cushion too.
        val along = play(balls(Triple(0, 300f, PoolTable.RADIUS + 0.1f)), PI.toFloat(), 0.4f)
        assertEquals(0, along.pocket[0])
        assertTrue(along.scratch)
    }

    companion object {
        /** The balls as Plato sets them up, where a real screenshot shows them. */
        fun rack() = PoolBalls().apply {
            val order = listOf(listOf(15, 3, 14, 10, 6), listOf(1, 4, 2, 5), listOf(13, 8, 11), listOf(12, 7), listOf(9))
            order.forEachIndexed { row, numbers ->
                numbers.forEachIndexed { k, b -> put(b, 220f + (k - (4 - row) / 2f) * 27.3f, 128.5f + row * 23.4f) }
            }
            put(0, PoolTable.WIDTH / 2, 677f)
        }

        /** After a first shot, on a real screenshot. */
        fun spread() = PoolBalls().apply {
            val at = listOf(
                380.2f to 834.1f, 168.1f to 598.9f, 388.4f to 579.8f, 303.2f to 658.2f, 344.9f to 622.7f, 420.1f to 585.9f, 476.4f to 569.8f, 423f to 668.2f,
                378.3f to 633.8f, 354.3f to 669.3f, 446.3f to 503.8f, 401.7f to 605.6f, 334.4f to 716.6f, 217.7f to 604.9f, 389.8f to 466.8f, 157.8f to 551.9f
            )
            at.forEachIndexed { b, (x, y) -> put(b, x - 138, y - 433) }
        }
    }
}
