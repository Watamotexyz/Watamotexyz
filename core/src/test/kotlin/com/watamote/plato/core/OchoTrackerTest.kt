package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OchoTrackerTest {
    private val red = Ocho.Color.RED
    private val blue = Ocho.Color.BLUE
    private val green = Ocho.Color.GREEN
    private val yellow = Ocho.Color.YELLOW

    /** @param lit my cards that the game lets me play; all those that the rules allow when null */
    private fun sight(top: Int, hand: List<Int>, vararg others: Int, lit: Set<Int>? = null, color: Int = Ocho.colorOf(top), owed: Boolean = false): OchoSight {
        val can = Ocho.playable(top, color, owed)
        return OchoSight(
            1f, OchoSeen(top, 0f, 0f, true), hand.map { OchoSeen(it, 0f, 0f, if (lit != null) it in lit else can shr it and 1L != 0L) },
            others.map { OchoOther(it, Pt(0f, 0f)) }, true
        )
    }

    private fun lacks(h: OchoHidden, card: Int) = h.not.map { it shr card and 1L == 1L }

    @Test
    fun whoDrawsCannotFollow() {
        val tracker = OchoTracker()
        val hand = listOf(Ocho.card(red, 3), Ocho.card(green, 5))
        tracker.update(sight(Ocho.card(red, 1), hand, 3))
        tracker.advise(OchoAction(hand[0]))
        val left = hand.drop(1)
        tracker.watch(sight(hand[0], left, 3))
        tracker.watch(sight(hand[0], left, 4))
        val state = tracker.update(sight(hand[0], left, 4))
        // Three that are neither red, nor a 3, nor a joker, and the new one that can be anything.
        for (card in listOf(Ocho.card(red, 7), Ocho.card(blue, 3), Ocho.EIGHT, Ocho.PLUS_4)) assertEquals(3, lacks(state.others[0], card).count { it })
        assertEquals(0, lacks(state.others[0], Ocho.card(blue, 4)).count { it })
        assertEquals(1, state.gone[Ocho.card(red, 1)])
        assertEquals(1, state.gone[hand[0]])
    }

    @Test
    fun plusCardsAddUp() {
        val tracker = OchoTracker()
        val plus = Ocho.card(red, Ocho.PLUS_2)
        val hand = listOf(plus, Ocho.card(blue, Ocho.PLUS_2), Ocho.card(green, 5))
        tracker.update(sight(Ocho.card(red, 1), hand, 5))
        tracker.advise(OchoAction(plus))
        tracker.watch(sight(plus, hand.drop(1), 5))
        val theirs = Ocho.card(yellow, Ocho.PLUS_2)
        tracker.watch(sight(theirs, hand.drop(1), 4))
        val state = tracker.update(sight(theirs, hand.drop(1), 4, owed = true))
        assertEquals(4, state.owed)
        // I answer, and they draw the six cards, a few at a time.
        tracker.advise(OchoAction(hand[1]))
        for (cards in listOf(4, 6, 9, 10)) tracker.watch(sight(hand[1], hand.drop(2), cards))
        val after = tracker.update(sight(hand[1], hand.drop(2), 10))
        assertEquals(0, after.owed)
        assertEquals(4, lacks(after.others[0], Ocho.card(red, Ocho.PLUS_2)).count { it })
        assertEquals(0, lacks(after.others[0], Ocho.card(blue, 2)).count { it })
    }

    @Test
    fun nothingIsOwedAfterIDrew() {
        val tracker = OchoTracker()
        val hand = listOf(Ocho.card(green, 5), Ocho.card(green, 6))
        tracker.update(sight(Ocho.card(red, 1), hand, 5, 6))
        val plus = Ocho.card(red, Ocho.PLUS_2)
        tracker.watch(sight(plus, hand, 5, 5))
        assertEquals(2, tracker.update(sight(plus, hand, 5, 5, owed = true)).owed)
        val more = hand + listOf(Ocho.card(blue, 1), Ocho.card(red, 9 - 1))
        assertTrue(tracker.isLate(sight(plus, more, 5, 5)))
        tracker.watch(sight(plus, more, 5, 5))
        val next = Ocho.card(blue, Ocho.PLUS_2)
        tracker.watch(sight(next, more, 4, 5))
        tracker.watch(sight(next, more, 4, 7))
        assertEquals(0, tracker.update(sight(next, more, 4, 7)).owed)
    }

    /** The cards that can be played decide, whatever was missed before. */
    @Test
    fun theGameTellsWhatIsOwed() {
        val plus = Ocho.card(red, Ocho.PLUS_2)
        val hand = listOf(Ocho.card(red, 4), Ocho.card(green, Ocho.PLUS_2))
        assertEquals(2, OchoTracker().update(sight(plus, hand, 7, owed = true)).owed)
        assertEquals(0, OchoTracker().update(sight(plus, hand, 7)).owed)
    }

    @Test
    fun theLitCardsTellTheColor() {
        val hand = listOf(Ocho.card(red, 4), Ocho.card(green, 2), Ocho.card(blue, 7))
        val state = OchoTracker().update(sight(Ocho.EIGHT, hand, 7, color = green.ordinal))
        assertEquals(1 shl green.ordinal, state.color)
        // None of mine: it is the one that I do not have.
        val dark = OchoTracker().update(sight(Ocho.EIGHT, hand, 7, color = yellow.ordinal))
        assertEquals(1 shl yellow.ordinal, dark.color)
    }

    @Test
    fun waitsAfterWhatIDid() {
        val tracker = OchoTracker()
        val skip = Ocho.card(red, Ocho.SKIP)
        val turn = Ocho.card(red, Ocho.REVERSE)
        val hand = listOf(Ocho.card(red, 4), skip, turn, Ocho.card(green, 2))
        val first = sight(Ocho.card(red, 1), hand, 5)
        assertFalse(tracker.isLate(first))
        tracker.update(first)
        assertFalse(tracker.isLate(first))
        assertTrue(tracker.isLate(sight(hand[0], hand.drop(1), 5)))
        assertTrue(tracker.isLate(sight(Ocho.card(red, 1), hand + Ocho.card(blue, 2), 5)))
        // They played: it is my turn again.
        assertFalse(tracker.isLate(sight(Ocho.card(red, 9 - 1), hand.drop(1), 4)))
        // With two players a skip card brings the turn back, and so may a reverse card.
        assertFalse(tracker.isLate(sight(skip, hand - skip, 5)))
        val reversed = sight(turn, hand - turn, 5)
        assertTrue(tracker.isLate(reversed))
        tracker.advise(OchoAction(turn))
        tracker.update(reversed)
        assertEquals(true, tracker.rules.reverseSkips)
    }

    @Test
    fun aNewGameForgetsTheLastOne() {
        val tracker = OchoTracker()
        tracker.update(sight(Ocho.card(red, 1), listOf(Ocho.card(red, 4)), 1))
        tracker.watch(sight(Ocho.card(red, 7), listOf(Ocho.card(red, 4)), 2))
        val state = tracker.update(sight(Ocho.card(blue, 6), (0 until 8).map { Ocho.card(green, it) }, 8))
        assertEquals(1, state.gone.sum())
        assertEquals(List(8) { 0L }, state.others[0].not.toList())
    }

    /** Whole games played by habit, seen at each step: what is said to be impossible never is. */
    @Test
    fun isNeverWrong() {
        for (n in 2..4) for (seed in 0 until 150L) {
            val isSpecial = seed % 2 == 0L
            val play = OchoPlay(n, OchoHabits())
            play.deal(OchoRules(reverseSkips = seed % 3 == 0L, playsDrawn = false), isSpecial, seed, 0)
            val tracker = OchoTracker()
            val told = ArrayList<String>()
            var turns = 0
            while (play.winner < 0 && turns++ < 200) {
                val mine = play.cards(0)
                val now = sight(play.top, mine, *IntArray(n - 1) { play.cards(it + 1).size }, color = play.color, owed = play.owed > 0)
                told += "${play.turn} plays on ${Ocho.name(play.top)} color ${play.color} owed ${play.owed}: ${(0 until n).map { p -> play.cards(p).map(Ocho::name) }}"
                if (play.turn == 0) {
                    val state = tracker.update(now)
                    assertEquals("n $n, seed $seed, turn $turns", play.owed, state.owed)
                    assertTrue(state.color shr play.color and 1 == 1)
                    for (p in 1 until n) {
                        // Each of their cards has to find a place in what is said about them.
                        assertTrue("n $n, seed $seed:\n${told.takeLast(7).joinToString("\n")}\nplayer $p, not ${state.others[p - 1].not.map { m -> (0 until Ocho.CARDS).filter { m shr it and 1L == 1L }.map(Ocho::name) }}", fits(play.cards(p), state.others[p - 1].not))
                    }
                } else tracker.watch(now)
                play.step()
            }
        }
    }

    private fun fits(cards: List<Int>, not: LongArray): Boolean {
        val owner = IntArray(not.size) { -1 }
        fun place(i: Int, seen: BooleanArray): Boolean = not.indices.any { k ->
            if (seen[k] || not[k] shr cards[i] and 1L == 1L) return@any false
            seen[k] = true
            (owner[k] < 0 || place(owner[k], seen)).also { if (it) owner[k] = i }
        }
        return cards.size == not.size && cards.indices.all { place(it, BooleanArray(not.size)) }
    }
}
