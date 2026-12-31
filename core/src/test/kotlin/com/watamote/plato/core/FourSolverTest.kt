package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FourSolverTest {
    private val solver = FourSolver()
    private val quick = FourSolver(choiceMs = 40)

    /** Rows from top to bottom, "x" for the player to move, "o" for the opponent. */
    private fun advise(vararg rows: String, budgetMs: Long = 2000): FourAdvice? {
        var mine = 0L
        var theirs = 0L
        rows.reversed().forEachIndexed { r, line ->
            line.forEachIndexed { c, ch ->
                if (ch == 'x') mine = mine or FourSolver.bit(c, r)
                if (ch == 'o') theirs = theirs or FourSolver.bit(c, r)
            }
        }
        return solver.advise(mine, theirs, Budget.ofMillis(budgetMs))
    }

    @Test
    fun takesTheWin() {
        val a = advise(
            "o......",
            "o......",
            "oxxx..."
        )!!
        assertEquals(4, a.column)
        assertEquals(0, a.row)
        assertEquals(Outlook.WIN, a.outlook)
        assertEquals(1, a.movesToWin)
    }

    @Test
    fun blocksThreeInARow() {
        val a = advise(
            "x......",
            "xooo.x."
        )!!
        assertEquals(4, a.column)
        assertTrue(a.blocks)
    }

    @Test
    fun blocksTheOpenThreeBeforeItExists() {
        // Two in the middle with both sides free: unless stopped now, the next piece makes a double threat.
        val a = advise(
            "...x...",
            "..oo..."
        )!!
        assertTrue("played ${a.column}", a.column in listOf(1, 4))
    }

    @Test
    fun neverPlaysUnderAWinningCell() {
        // The opponent owns the second row on columns 1-3: column 0 and 4 must not be filled at the bottom.
        val a = advise(
            ".ooo...",
            ".xox..x"
        )!!
        assertTrue(a.avoid.containsAll(listOf(0, 4)))
        assertFalse(a.column in listOf(0, 4))
    }

    @Test
    fun fullOrFinishedGridsHaveNoAdvice() {
        assertNull(advise("xxx....", "oooo..."))
    }

    /** From a real lost game: red owns the third cell of column 4, so nobody of ours may fill the second. */
    @Test
    fun leavesTheTrapColumnAlone() {
        val a = advise(
            "..xx.x.",
            "..xo.oo",
            "x.ox.ox",
            "ooxoxoo"
        )!!
        assertTrue("avoid=${a.avoid}", 4 in a.avoid)
        assertFalse(a.column == 4)
    }

    /** Two moves later in the same game red has filled it: now that cell must be taken. */
    @Test
    fun blocksInTheSameGame() {
        val a = advise(
            "..xx.xx",
            "..xo.oo",
            "x.oxoox",
            "ooxoxoo"
        )!!
        assertEquals(4, a.column)
        assertEquals(2, a.row)
        assertTrue(a.blocks)
    }

    private fun column(board: Pair<Long, Long>, c: Int) =
        FourSolver.possible(board.first or board.second) and (0x3fL shl c * 7)

    /** The board after a move, seen by the next player. */
    private fun Pair<Long, Long>.play(c: Int) = second to (first or column(this, c))

    /**
     * Lines "moves;s0,..,s6" where the sign tells win, draw or loss for the player to move and "x"
     * marks a full column. The scores come from another solver.
     */
    @Test
    fun knowsWhereEveryMoveLeads() {
        val lines = javaClass.getResourceAsStream("/four_positions.txt")!!.bufferedReader().readLines()
        assertTrue(lines.size > 200)
        val proof = FourProof()
        for (line in lines) {
            val (moves, scores) = line.split(";")
            var board = 0L to 0L
            for (m in moves) board = board.play(m - '0')
            val exact = scores.split(",").map { it.toIntOrNull()?.let(Integer::signum) }
            for (c in 0..6) {
                val after = board.play(c)
                val found = when {
                    column(board, c) == 0L -> null
                    FourSolver.hasFour(after.second) -> 1
                    else -> -proof.Search(Budget.ofMillis(60_000)).outcome(after.first, after.first or after.second)
                }
                assertEquals("$moves then $c", exact[c], found)
            }
            val advice = quick.advise(board.first, board.second, Budget.ofMillis(60_000))!!
            val best = exact.filterNotNull().max()
            assertEquals("$moves: ${advice.column}", best, exact[advice.column])
            assertEquals(moves, listOf(Outlook.LOSS, Outlook.DRAW, Outlook.WIN)[best + 1], advice.outlook)
        }
    }

    /** @return 1 when the helper wins, 0 for a draw, -1 when it loses */
    private fun game(helperStarts: Boolean, opponent: (Pair<Long, Long>) -> Int): Int {
        var board = 0L to 0L
        var ours = helperStarts
        while (true) {
            if (FourSolver.possible(board.first or board.second) == 0L) return 0
            board = board.play(if (ours) quick.advise(board.first, board.second, Budget.ofMillis(60_000))!!.column else opponent(board))
            if (FourSolver.hasFour(board.second)) return if (ours) 1 else -1
            ours = !ours
        }
    }

    private fun legal(board: Pair<Long, Long>) = (0..6).filter { column(board, it) != 0L }

    @Test
    fun alwaysWinsWhenItStarts() {
        val proof = FourProof()
        for (seed in 1..6) {
            val random = Random(seed)
            // Someone who never makes a mistake.
            val result = game(helperStarts = true) { board ->
                val outcomes = legal(board).associateWith { c ->
                    val after = board.play(c)
                    if (FourSolver.hasFour(after.second)) 1
                    else -proof.Search(Budget.ofMillis(60_000)).outcome(after.first, after.first or after.second)
                }
                outcomes.filterValues { it == outcomes.values.max() }.keys.random(random)
            }
            assertEquals(1, result)
        }
    }

    /** Whoever starts in the middle can win by playing perfectly, as in a real lost game. People do not. */
    @Test
    fun turnsTheGameAroundWhenTheOtherStarts() {
        val look = FourLookAhead(16)
        val results = (1..6).map { seed ->
            val random = Random(seed)
            game(helperStarts = false) { board ->
                if (board.second == 0L) 3 else legal(board).maxByOrNull { c ->
                    val after = board.play(c)
                    if (FourSolver.hasFour(after.second)) 100_000
                    else random.nextInt(40) - look.score(after.first, after.first or after.second, 6)
                }!!
            }
        }
        assertTrue("$results", results.count { it > 0 } >= 5)
    }
}
