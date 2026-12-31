package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class FourSolverTest {
    private val solver = FourSolver()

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
        return solver.advise(mine, theirs, budgetMs)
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

    /**
     * Compares with exact scores: -Pplato.four=file, lines "moves;s0,..,s6" where the sign tells
     * win, draw or loss for the player to move and "x" marks a full column.
     */
    @Test
    fun agreesWithExactScores() {
        val path = System.getProperty("plato.four").orEmpty()
        assumeTrue("no reference given", path.isNotEmpty())
        val limits = System.getProperty("plato.nodes").orEmpty().ifEmpty { "300000,1000000,3000000" }
        val lines = File(path).readLines().filter { it.isNotBlank() }
        val failures = limits.split(",").map { it.toLong() }.parallelStream().map { compare(lines, it) }.toList()
        assertEquals(emptyList<String>(), failures.flatten())
    }

    /** @return proofs that contradict the reference. */
    private fun compare(lines: List<String>, limit: Long): List<String> {
        val report = StringBuilder()
            val fresh = FourSolver()
            val total = IntArray(42)
            val good = IntArray(42)
            val proven = IntArray(42)
            val wrongProof = ArrayList<String>()
            val misses = ArrayList<String>()
            var nodes = 0L
            val started = System.nanoTime()
            for (line in lines) {
                val (moves, scores) = line.split(";")
                var me = 0L
                var other = 0L
                for (m in moves) {
                    val piece = FourSolver.possible(me or other) and (0x3fL shl (m - '0') * 7)
                    val next = other
                    other = me or piece
                    me = next
                }
                val exact = scores.split(",").map { it.toIntOrNull() }
                val best = exact.filterNotNull().max()
                val a = fresh.advise(me, other, 60_000, limit)!!
                nodes += a.nodes
                val ply = moves.length
                total[ply]++
                if (Integer.signum(exact[a.column]!!) == Integer.signum(best)) good[ply]++
                else misses.add("$moves -> ${a.column} (${a.outlook}, depth ${a.depth}) exact=$scores")
                val claim = when (a.outlook) {
                    Outlook.WIN -> 1
                    Outlook.LOSS -> -1
                    Outlook.DRAW -> 0
                    Outlook.UNCLEAR -> null
                }
                if (claim != null) {
                    proven[ply]++
                    if (claim != Integer.signum(best)) wrongProof.add("$moves claims ${a.outlook} exact=$scores")
                }
            }
            val seconds = (System.nanoTime() - started) / 1e9
            report.appendLine("== $limit nodes: ${good.sum()}/${total.sum()} best result, ${(nodes / seconds / 1e6).toInt()} Mnodes/s")
            for (from in 0 until 36 step 4) {
                val r = from until from + 4
                report.appendLine(
                    "   plies $from-${from + 3}: good ${r.sumOf { good[it] }}/${r.sumOf { total[it] }}" +
                        " solved ${r.sumOf { proven[it] }}"
                )
            }
            misses.take(8).forEach { report.appendLine("   miss $it") }
            println(report)
            return wrongProof
    }
}
