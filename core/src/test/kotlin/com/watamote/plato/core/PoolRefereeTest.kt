package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PoolRefereeTest {
    private fun PoolBalls.without(vararg balls: Int) = copy().apply { for (b in balls) present = present and (1 shl b).inv() }

    private fun shot(first: Int, balls: PoolBalls, vararg potted: Int) = PoolShot().apply {
        this.first = first
        potted.forEachIndexed { i, b -> this.potted[i] = b }
        pots = potted.size
        this.balls.present = balls.without(*potted).present
    }

    @Test
    fun givesTheGroupOfMyFirstBall() {
        val referee = PoolReferee()
        val rack = PoolTableTest.rack()
        referee.onMyTurn(rack)
        assertTrue(referee.isBreak)
        assertFalse(referee.needsGroup)
        // A ball pocketed by the break gives nothing.
        val spread = PoolTableTest.spread()
        referee.onMyShot(spread.without(4), 0)
        referee.onMyTurn(spread.without(4))
        assertFalse(referee.isBreak)
        assertTrue(referee.rules.isOpen)
        referee.onMyShot(spread.without(4, 12), 12)
        assertEquals(PoolRules.STRIPES, referee.rules.mine)
        referee.onMyTurn(spread.without(4, 12))
        assertEquals(PoolRules.STRIPES, referee.rules.mine)
        // The next game starts from nothing.
        referee.onMyTurn(rack)
        assertTrue(referee.rules.isOpen && referee.isBreak)
    }

    @Test
    fun givesTheOtherGroupAfterTheirBall() {
        val referee = PoolReferee()
        val spread = PoolTableTest.spread()
        referee.onMyTurn(PoolTableTest.rack())
        referee.onMyShot(spread, 0)
        referee.onMyTurn(spread.without(3))
        assertEquals(PoolRules.STRIPES, referee.rules.mine)
    }

    @Test
    fun asksWhenItCannotKnow() {
        val referee = PoolReferee()
        val spread = PoolTableTest.spread()
        referee.onMyTurn(spread.without(3, 12))
        assertTrue(referee.needsGroup)
        referee.onPointed(6)
        assertFalse(referee.needsGroup)
        assertEquals(PoolRules.SOLIDS, referee.rules.mine)
        // Both kinds fell while the other one played.
        val other = PoolReferee()
        other.onMyTurn(PoolTableTest.rack())
        other.onMyShot(spread, 0)
        other.onMyTurn(spread)
        other.onMyTurn(spread.without(3, 12))
        assertTrue(other.needsGroup)
    }

    @Test
    fun correctsItself() {
        val referee = PoolReferee()
        val spread = PoolTableTest.spread()
        referee.onMyTurn(PoolTableTest.rack())
        referee.onMyShot(spread, 0)
        referee.onMyShot(spread.without(3), 3)
        assertEquals(PoolRules.SOLIDS, referee.rules.mine)
        // The 3 was only hidden.
        referee.onMyTurn(spread)
        assertTrue(referee.rules.isOpen)
        referee.onPointed(12)
        assertEquals(PoolRules.STRIPES, referee.rules.mine)
        referee.onPointed(8)
        assertTrue(referee.rules.isOpen)
    }

    @Test
    fun knowsNineBall() {
        val referee = PoolReferee()
        referee.onMyTurn(PoolTableTest.spread().without(10, 11, 12, 13, 14, 15))
        assertEquals(PoolMode.NINE, referee.rules.mode)
        assertFalse(referee.needsGroup)
    }

    @Test
    fun judgesEightBall() {
        val all = PoolTableTest.spread()
        val open = PoolRules(PoolMode.EIGHT)
        val mine = PoolRules(PoolMode.EIGHT, PoolRules.SOLIDS, PoolRules.STRIPES)
        assertEquals(PoolRules.SOLIDS, open.judge(shot(3, all, 3), all.present).rules.mine)
        assertEquals(PoolRules.End.AGAIN, open.judge(shot(3, all, 3), all.present).end)
        assertEquals(PoolRules.End.PASS, mine.judge(shot(3, all), all.present).end)
        assertFalse(mine.judge(shot(3, all), all.present).inHand)
        // Nothing touched, the ball of the other one first, or the cue ball in a pocket: a foul.
        for (foul in listOf(shot(0, all), shot(12, all, 3), shot(3, all, 3, 0))) {
            assertEquals(PoolRules.End.PASS, mine.judge(foul, all.present).end)
            assertTrue(mine.judge(foul, all.present).inHand)
        }
        assertEquals(PoolRules.End.LOST, mine.judge(shot(3, all, 8), all.present).end)
        val end = all.without(1, 2, 3, 4, 5, 6, 7)
        assertEquals(PoolRules.End.WON, mine.judge(shot(8, end, 8), end.present).end)
        assertEquals(PoolRules.End.LOST, mine.judge(shot(8, end, 8, 0), end.present).end)
    }

    @Test
    fun judgesNineBall() {
        val all = PoolTableTest.spread().without(10, 11, 12, 13, 14, 15)
        val rules = PoolRules(PoolMode.NINE)
        assertEquals(PoolRules.End.WON, rules.judge(shot(1, all, 9), all.present).end)
        assertEquals(PoolRules.End.AGAIN, rules.judge(shot(1, all, 5), all.present).end)
        assertTrue(rules.judge(shot(2, all, 9), all.present).inHand)
    }
}
