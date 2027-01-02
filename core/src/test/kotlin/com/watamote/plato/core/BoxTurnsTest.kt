package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BoxTurnsTest {
    private val layout = BoxLayout(5, 5)

    @Test
    fun oneLineOfEach() {
        assertEquals(true, BoxTurns.isMine(layout, emptySet(), emptySet()))
        assertEquals("they did not play yet", false, BoxTurns.isMine(layout, emptySet(), setOf(3)))
        assertEquals(true, BoxTurns.isMine(layout, emptySet(), setOf(3, 40)))
        assertEquals("another line of mine, then not theirs", false, BoxTurns.isMine(layout, emptySet(), setOf(3, 40, 41)))
        assertNull("another game", BoxTurns.isMine(layout, setOf(3, 40), setOf(5)))
    }

    @Test
    fun closingABoxGivesAnotherTurn() {
        val (top, bottom, left, right) = layout.around[0].toList()
        val before = setOf(top, bottom, left)
        assertEquals("I closed it", true, BoxTurns.isMine(layout, before, before + right))
        assertEquals("then I played elsewhere", false, BoxTurns.isMine(layout, before, before + right + 50))
        assertEquals("or they closed it, and have to play again", false, BoxTurns.isMine(layout, before, before + 50 + right))
        assertEquals("they did", true, BoxTurns.isMine(layout, before, before + 50 + right + 20))
    }

    /** Whole games at random: it is never wrong when it says no. */
    @Test
    fun neverWaitsForNothing() {
        var told = 0
        for (game in 1..40) {
            val random = Random(game)
            val drawn = BooleanArray(layout.lines)
            val position = Position(layout, drawn)
            fun lines() = position.free.indices.filter { !position.free[it] }.toSet()
            var mine = true
            var mark = emptySet<Int>()
            while (position.left > 0) {
                val free = position.free.indices.filter { position.free[it] }
                // Mostly good moves: one that closes a box when there is one.
                val line = free.filter { random.nextInt(4) > 0 && layout.sides[it].any { b -> b >= 0 && layout.around[b].count { l -> position.free[l] } == 1 } }
                    .randomOrNull(random) ?: free.random(random)
                if (position.draw(line) == 0) mine = !mine
                val answer = BoxTurns.isMine(layout, mark, lines())
                if (mine) {
                    assertNotEquals("game $game", false, answer)
                    mark = lines()
                } else if (answer == false) told++
            }
        }
        assertTrue("$told", told > 300)
    }
}
