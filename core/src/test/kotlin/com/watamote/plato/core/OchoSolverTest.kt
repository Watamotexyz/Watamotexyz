package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OchoSolverTest {
    private val red = Ocho.Color.RED
    private val blue = Ocho.Color.BLUE
    private val green = Ocho.Color.GREEN
    private val yellow = Ocho.Color.YELLOW
    private val rules = OchoRules(reverseSkips = true, playsDrawn = false)

    private fun best(state: OchoState, games: Int = 4000): OchoChoice {
        val solver = OchoSolver(rules)
        val can = state.hand.filter { Ocho.playable(state.top, state.color.countTrailingZeroBits(), state.owed > 0) shr it and 1L != 0L }
        return solver.compare(state, solver.actions(state, can), Budget.ofMillis(30_000), games)[0]
    }

    @Test
    fun whatCanBePlayed() {
        fun can(card: Int, top: Int, owed: Boolean = false, color: Int = Ocho.colorOf(top)) = Ocho.playable(top, color, owed) shr card and 1L == 1L
        val red3 = Ocho.card(red, 3)
        assertTrue(can(Ocho.card(red, 7), red3) && can(Ocho.card(blue, 3), red3) && can(Ocho.EIGHT, red3) && can(Ocho.SKULL, red3))
        assertTrue(!can(Ocho.card(blue, 4), red3) && !can(Ocho.GHOST, red3))
        // A plus card is only answered by another one, or by a shield.
        val plus = Ocho.card(red, Ocho.PLUS_2)
        assertTrue(can(Ocho.card(blue, Ocho.PLUS_2), plus, true) && can(Ocho.PLUS_4, plus, true) && can(Ocho.SHIELD, plus, true))
        assertTrue(!can(Ocho.card(red, 4), plus, true) && !can(Ocho.EIGHT, plus, true) && can(Ocho.card(red, 4), plus))
        assertTrue(can(Ocho.card(green, 1), Ocho.EIGHT, color = green.ordinal) && !can(Ocho.card(red, 1), Ocho.EIGHT, color = green.ordinal))
    }

    @Test
    fun finishes() {
        val choice = best(OchoState(listOf(Ocho.card(red, 4)), listOf(OchoHidden(1)), Ocho.card(red, 1), 1))
        assertEquals(Ocho.card(red, 4), choice.action.card)
        assertEquals(1f, choice.chance, 0f)
    }

    /** They have one card left: a plus card makes them draw, unless they have one too. */
    @Test
    fun stopsWhoIsAboutToWin() {
        val plus = Ocho.card(red, Ocho.PLUS_2)
        val hand = listOf(Ocho.card(red, 4), plus, Ocho.card(green, 6), Ocho.card(yellow, 1))
        assertEquals(plus, best(OchoState(hand, listOf(OchoHidden(1)), Ocho.card(red, 1), 1)).action.card)
    }

    /** A skip card brings the turn back: two cards in a row win at once. */
    @Test
    fun playsTwiceToFinish() {
        val skip = Ocho.card(red, Ocho.SKIP)
        val choice = best(OchoState(listOf(Ocho.card(red, 4), skip), listOf(OchoHidden(1)), Ocho.card(red, 1), 1))
        assertEquals(skip, choice.action.card)
        assertEquals(1f, choice.chance, 0f)
    }

    /** They drew on blue: to ask for it again makes them draw once more. */
    @Test
    fun asksForWhatTheyLack() {
        val noBlue = Ocho.ofColor(blue.ordinal) or Ocho.sameKind(Ocho.EIGHT) or Ocho.sameKind(Ocho.PLUS_4)
        val hand = listOf(Ocho.EIGHT, Ocho.card(blue, 2), Ocho.card(green, 6))
        val state = OchoState(hand, listOf(OchoHidden(LongArray(2) { noBlue })), Ocho.card(red, 1), 1)
        assertEquals(OchoAction(Ocho.EIGHT, blue.ordinal), best(state, 20_000).action)
    }

    /** Against the habits that it uses itself, which are not bad. */
    @Test
    fun winsMoreOften() {
        var won = 0
        val games = 160
        for (g in 0 until games) {
            val table = OchoPlay(2, OchoHabits())
            table.deal(rules, false, 900L + g, g % 2)
            val solver = OchoSolver(rules)
            while (table.winner < 0) {
                if (table.turn != 0) { table.step(); continue }
                val state = table.seen(false)
                val can = state.hand.filter { Ocho.playable(table.top, table.color, table.owed > 0) shr it and 1L != 0L }
                val action = if (can.isEmpty()) OchoAction(OchoAction.DRAW)
                else solver.compare(state, solver.actions(state, can), Budget.ofMillis(30_000), 300, seed = g.toLong())[0].action
                table.does(0, action)
            }
            if (table.winner == 0) won++
        }
        assertTrue("$won of $games", won > games * 0.52)
    }
}
