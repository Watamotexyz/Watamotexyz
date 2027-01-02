package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DraughtsSearchTest {
    /** One line for each row: m and M are mine, w and W theirs. */
    private fun board(rules: DraughtsRules, rows: String, isMine: Boolean = true): DraughtsBoard {
        val all = LongArray(4)
        for ((r, row) in rows.trimIndent().lines().withIndex()) for ((c, piece) in row.withIndex()) {
            val kind = "mMwW".indexOf(piece)
            if (kind >= 0) all[kind] = all[kind] or (1L shl rules.square(r, c).also { require(it >= 0) { "$r $c" } })
        }
        return DraughtsBoard(rules, all[0], all[1], all[2], all[3], isMine)
    }

    /** Tries everything: 1 when whoever plays wins within that many moves, -1 when they lose, 0 otherwise. */
    private fun outcome(b: DraughtsBoard, depth: Int): Int {
        val moves = b.moves()
        if (moves.isEmpty()) return -1
        if (depth == 0) return 0
        return moves.maxOf { -outcome(b.after(it), depth - 1) }
    }

    @Test
    fun findsEveryVictory() {
        val random = Random(9)
        var won = 0
        for (rules in DraughtsRules.values()) repeat(150) {
            val places = (0 until rules.squares).shuffled(random).take(5).map { 1L shl it }
            val b = DraughtsBoard(
                rules, places[0] and rules.top.inv(), places[1] or (places[0] and rules.top), places[2] and rules.bottom.inv(),
                if (random.nextBoolean()) places[3] else 0L, random.nextBoolean()
            )
            if (b.moves().isEmpty() || b.theirs == 0L || b.mine == 0L) return@repeat
            val exact = outcome(b, 5)
            val line = DraughtsSearch(rules).think(b, Budget.ofMillis(20_000), deepest = 7)!!
            if (exact > 0) {
                won++
                assertTrue("$b", line.isWon)
                assertEquals("$b", -1, outcome(b.after(line.moves[0]), 6))
            }
            if (exact < 0) assertTrue("$b", line.isLost)
        }
        assertTrue("$won", won > 15)
    }

    /** A king and a man more must be enough, whatever the other one does. */
    @Test
    fun winsWithMore() {
        val starts = listOf(
            board(DraughtsRules.ENGLISH, """
                .w.....w
                ........
                ........
                ......m.
                .....m..
                ..m.....
                ........
                m.m.....
            """),
            board(DraughtsRules.ENGLISH, """
                ........
                ........
                .M......
                ........
                ...M....
                ........
                ........
                ......W.
            """),
            board(DraughtsRules.INTERNATIONAL, """
                .w.w.w....
                w.........
                ..........
                ..........
                ..........
                ..........
                .........m
                ....m.m.m.
                ...m.m....
                ..m.......
            """)
        )
        for (start in starts) {
            val mine = DraughtsSearch(start.rules)
            val theirs = DraughtsSearch(start.rules)
            var b = start
            val past = ArrayList<DraughtsBoard>()
            var plies = 0
            while (b.moves().isNotEmpty() && plies++ < 120) {
                val line = (if (b.isMine) mine else theirs).think(b, Budget.ofMillis(if (b.isMine) 60 else 20), past)!!
                past.add(b)
                b = b.after(line.moves[0])
            }
            assertTrue("after $plies:\n$b", b.moves().isEmpty() && !b.isMine)
        }
    }

    @Test
    fun countsWhatTrapsBring() {
        // Giving one man away takes two back.
        val b = board(DraughtsRules.ENGLISH, """
            ........
            ........
            .....w..
            ........
            .w.w....
            ........
            ...m....
            m.m.....
        """)
        val line = DraughtsSearch(b.rules).think(b, Budget.ofMillis(300))!!
        val advice = DraughtsBrain.explain(b, line)
        assertEquals(line.moves[0], advice.move)
        assertTrue("${line.moves.map { it.path }} ${advice.trap} ${advice.gain} ${advice.winsIn}", advice.winsIn > 0 || advice.gain > 0)
    }

    /** What it does while the other one plays must never delay the answer. */
    @Test
    fun answersInTime() {
        val background = java.util.concurrent.Executors.newSingleThreadExecutor()
        val brain = DraughtsBrain(2) { background.execute(it) }
        brain.warmUp()
        for (rules in DraughtsRules.values()) {
            var b = DraughtsBoard.start(rules, true)
            repeat(12) {
                val started = System.nanoTime()
                val best = brain.advise(b, emptyList(), emptyList(), 50)!!
                val took = (System.nanoTime() - started) / 1_000_000
                assertTrue("$took ms", it == 0 || took < 250)
                b = b.after(best.move)
                brain.expect(b, emptyList())
                Thread.sleep(20)
                b = b.after(b.moves().last())
            }
        }
        brain.stop()
        background.shutdown()
        assertTrue(background.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test
    fun goesOnWithAStartedMove() {
        val b = board(DraughtsRules.ENGLISH, """
            ........
            ..w.w...
            ........
            ..w.w...
            ...m....
            ........
            ........
            m.......
        """)
        val brain = DraughtsBrain(1) { }
        for (m in b.moves().filter { it.path.size > 1 }) {
            assertEquals(m, brain.advise(b, emptyList(), listOf(m), 100)!!.move)
        }
        // Whoever can take has to.
        assertTrue(brain.advise(b, emptyList(), emptyList(), 100)!!.move.taken != 0L)
    }
}
