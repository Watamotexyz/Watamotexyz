package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BoxSolverTest {
    /** The rules and nothing else: value of every position, for a small board. */
    private class Rules(val layout: BoxLayout) {
        val all = (1 shl layout.lines) - 1
        private val masks = IntArray(layout.boxes) { b -> layout.around[b].sumOf { 1 shl it } }
        val values = ByteArray(all + 1)

        init {
            for (drawn in all - 1 downTo 0) {
                var best = Int.MIN_VALUE
                for (line in 0 until layout.lines) {
                    val bit = 1 shl line
                    if (drawn and bit != 0) continue
                    val after = drawn or bit
                    var closed = 0
                    for (b in layout.sides[line]) if (b >= 0 && after and masks[b] == masks[b]) closed++
                    best = maxOf(best, if (closed > 0) closed + values[after] else -values[after])
                }
                values[drawn] = best.toByte()
            }
        }

        fun canTake(drawn: Int) = masks.any { Integer.bitCount(it and drawn) == 3 }
    }

    private fun BoxLayout.unpack(drawn: Int) = BooleanArray(lines) { drawn shr it and 1 != 0 }

    @Test
    fun worksOutEveryPositionOfASmallBoard() {
        for ((columns, rows) in listOf(1 to 1, 2 to 1, 2 to 2, 3 to 2, 4 to 2, 3 to 3)) {
            val layout = BoxLayout(columns, rows)
            val rules = Rules(layout)
            val solver = BoxSolver(layout)
            val random = Random(1)
            val step = maxOf(1, rules.all / 200_000)
            var drawn = 0
            while (drawn < rules.all) {
                if (!rules.canTake(drawn)) {
                    assertEquals("$columns x $rows, position $drawn", rules.values[drawn].toInt(), solver.exact(layout.unpack(drawn)))
                }
                drawn += 1 + if (step > 1) random.nextInt(2 * step) else 0
            }
        }
    }

    /** Someone who never gives a box if it can be avoided, takes all there is, then opens the smallest. */
    private fun careful(layout: BoxLayout, drawn: BooleanArray, random: Random): Int {
        val position = Position(layout, drawn)
        position.lastString()?.let { return it.take }
        val lines = (0 until layout.lines).filter { !drawn[it] }
        return lines.filter { position.isSafe(it) }.randomOrNull(random)
            ?: lines.shuffled(random).minByOrNull { Position(layout, drawn).give(it) }!!
    }

    @Test
    fun givesNothingAtTheStart() {
        val layout = BoxLayout(5, 5)
        for (game in 1..12) {
            val random = Random(game)
            val drawn = BooleanArray(layout.lines)
            repeat(10) {
                val safe = Position(layout, drawn).run { free.indices.filter { free[it] && isSafe(it) } }
                drawn[safe.random(random)] = true
            }
            // Hardly any time, to compare the lines badly.
            val advice = BoxSolver(layout).advise(drawn, 0, Budget.ofMillis(5), compareMs = 1, isAlone = true)!!
            assertEquals("game $game", BoxMove.SAFE, advice.move)
        }
    }

    @Test
    fun beatsCarefulPeople() {
        // With so little time, like on a phone that is much slower.
        for ((size, games) in listOf(4 to 12, 5 to 6)) for (game in 1..games) {
            val layout = BoxLayout(size, size)
            val solver = BoxSolver(layout)
            val random = Random(game)
            val drawn = BooleanArray(layout.lines)
            var mine = game % 2 == 0
            var lead = 0
            while (drawn.any { !it }) {
                val line = if (mine) solver.advise(drawn, lead, Budget.ofMillis(60), compareMs = 20)!!.line else careful(layout, drawn, random)
                assertFalse("drawn twice", drawn[line])
                val closed = Position(layout, drawn).draw(line)
                drawn[line] = true
                if (closed > 0) lead += if (mine) closed else -closed else mine = !mine
            }
            // A board with an even number of boxes can end in a draw.
            assertTrue("$size x $size, game $game: $lead", if (size % 2 == 0) lead >= 0 else lead > 0)
        }
    }
}
