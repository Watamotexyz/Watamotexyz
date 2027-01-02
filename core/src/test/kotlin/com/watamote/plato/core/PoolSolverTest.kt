package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

class PoolSolverTest {
    private val solver = PoolSolver(PoolPhysics())
    private val solids = PoolRules(PoolMode.EIGHT, PoolRules.SOLIDS, PoolRules.STRIPES)

    private fun balls(vararg at: Triple<Int, Float, Float>) = PoolBalls().apply { for ((b, x, y) in at) put(b, x, y) }

    private fun solve(balls: PoolBalls, rules: PoolRules, inHand: Boolean = false, breaking: Boolean = false) =
        solver.solve(balls, rules, inHand, breaking, Budget.ofMillis(10_000)).also { assertNotNull(it) }!!

    /** What the advice leads to when it is played exactly. */
    private fun play(balls: PoolBalls, a: PoolAdvice) =
        PoolSimulator().play(balls.copy().apply { put(0, a.cue.x, a.cue.y) }, a.angle, a.power, PoolPhysics(), PoolShot())

    @Test
    fun pocketsWhatIsEasy() {
        // In line with the pocket at the top left.
        val table = balls(Triple(0, 200f, 200f), Triple(3, 100f, 100f), Triple(12, 400f, 700f), Triple(8, 300f, 600f))
        val a = solve(table, solids)
        assertEquals(PoolAdvice.Kind.POT, a.kind)
        assertEquals(3, a.ball)
        assertEquals(0, a.pocket)
        assertTrue("chance ${a.chance}", a.chance > 0.9f)
        assertTrue(play(table, a).isPotted(3))
        // The ghost ball touches the other one.
        assertEquals(2 * PoolTable.RADIUS, hypot(a.ghost.x - 100f, a.ghost.y - 100f), 0.1f)
    }

    @Test
    fun goesAroundWhatIsInTheWay() {
        // The 12 is between the cue ball and the 3, and no other ball is mine.
        val table = balls(Triple(0, 220f, 700f), Triple(3, 220f, 300f), Triple(12, 220f, 500f), Triple(13, 190f, 500f), Triple(14, 250f, 500f), Triple(8, 400f, 60f))
        val a = solve(table, solids)
        val shot = play(table, a)
        assertEquals("touches the ${shot.first} first", 3, shot.first)
        assertTrue(!shot.scratch)
    }

    @Test
    fun touchesTheRightBallFirst() {
        val random = Random(5)
        val rules = listOf(solids, solids.swapped(), PoolRules(PoolMode.EIGHT), PoolRules(PoolMode.NINE))
        for (i in 0 until 24) {
            val rule = rules[i % rules.size]
            val table = PoolBalls()
            for (b in if (rule.mode == PoolMode.NINE) 0..9 else 0..15) while (b !in table) {
                val x = 14 + random.nextFloat() * 415
                val y = 14 + random.nextFloat() * 856
                if (table.isFree(x, y, margin = 0.3f)) table.put(b, x, y)
            }
            val a = solve(table, rule, inHand = i % 3 == 0)
            val shot = play(table, a)
            val verdict = rule.judge(shot, table.present)
            assertTrue("table $i: ${a.kind} touches ${shot.first}", rule.targets(table.present) shr shot.first and 1 != 0)
            assertTrue("table $i: scratch", !shot.scratch)
            assertNotEquals("table $i", PoolRules.End.LOST, verdict.end)
            if (a.ball > 0) assertTrue("table $i: ${a.kind} of ${a.ball}", shot.isPotted(a.ball))
        }
    }

    @Test
    fun keepsTheEightForTheEnd() {
        // The 8 is at the edge of a pocket, the last solid is far away.
        val before = balls(Triple(0, 220f, 400f), Triple(8, 25f, 25f), Triple(2, 380f, 700f), Triple(11, 100f, 800f))
        assertEquals(2, solve(before, solids).first)
        val end = balls(Triple(0, 220f, 400f), Triple(8, 25f, 25f), Triple(11, 100f, 800f), Triple(12, 120f, 700f))
        val a = solve(end, solids)
        assertEquals(8, a.ball)
        assertEquals(PoolRules.End.WON, solids.judge(play(end, a), end.present).end)
        assertTrue(a.value > 0.9f)
    }

    @Test
    fun takesTheNineWhenItCan() {
        // The 1 pushes the 9 into the pocket: that wins at once.
        val table = balls(Triple(0, 220f, 220f), Triple(1, 100f, 100f), Triple(9, 60f, 60f), Triple(2, 300f, 800f), Triple(3, 50f, 700f), Triple(4, 400f, 400f), Triple(5, 420f, 600f))
        val rules = PoolRules(PoolMode.NINE)
        val a = solve(table, rules)
        assertEquals(9, a.ball)
        assertEquals(1, a.first)
        assertEquals(PoolAdvice.Kind.COMBO, a.kind)
        assertEquals(PoolRules.End.WON, rules.judge(play(table, a), table.present).end)
    }

    @Test
    fun putsTheCueBallWhereItHelps() {
        val table = balls(Triple(3, 220f, 300f), Triple(12, 220f, 500f), Triple(13, 190f, 530f), Triple(14, 250f, 530f), Triple(8, 400f, 60f))
        val a = solve(table, solids, inHand = true)
        assertEquals(3, a.ball)
        assertTrue(table.isFree(a.cue.x, a.cue.y))
        assertTrue("chance ${a.chance}", a.chance >= 0.9f)
    }

    @Test
    fun breaksFromBehindTheLine() {
        val table = PoolTableTest.rack()
        val a = solve(table, PoolRules(PoolMode.EIGHT), inHand = true, breaking = true)
        assertEquals(PoolAdvice.Kind.BREAK, a.kind)
        assertTrue(a.cue.y > PoolTable.HEAD_LINE)
        assertTrue(a.power > 0.7f)
        assertTrue(!play(table, a).scratch)
        // From where the cue ball is, when it must not move.
        val b = solve(table, PoolRules(PoolMode.EIGHT), breaking = true)
        assertEquals(table.y[0], b.cue.y, 0f)
        assertTrue(abs(turnFrom((-PI / 2).toFloat(), b.angle)) < 0.05f)
    }

    @Test
    fun looksForSpecialShotsWhenTheyCount() {
        val table = balls(Triple(0, 200f, 200f), Triple(3, 100f, 100f), Triple(5, 320f, 420f), Triple(6, 60f, 420f), Triple(12, 400f, 700f), Triple(8, 300f, 600f))
        val rules = PoolRules(PoolMode.TRICK, PoolRules.SOLIDS, PoolRules.STRIPES)
        val a = solve(table, rules)
        assertTrue("${a.kind}", a.kind in listOf(PoolAdvice.Kind.COMBO, PoolAdvice.Kind.BANK, PoolAdvice.Kind.KICK, PoolAdvice.Kind.KISS))
        assertTrue(PoolRules.points(play(table, a), PoolRules.SOLIDS) > 0)
    }

    @Test
    fun alwaysAnswersInTime() {
        solve(PoolTableTest.spread(), solids)
        for (rules in listOf(solids, solids.swapped(), PoolRules(PoolMode.EIGHT))) for (inHand in listOf(false, true)) {
            val start = System.nanoTime()
            // Even on a phone that is far too slow for all that.
            assertNotNull(solver.solve(PoolTableTest.spread(), rules, inHand, budget = Budget.ofMillis(60)))
            val spent = (System.nanoTime() - start) / 1e6
            assertTrue("$spent ms", spent < 600)
        }
    }
}
