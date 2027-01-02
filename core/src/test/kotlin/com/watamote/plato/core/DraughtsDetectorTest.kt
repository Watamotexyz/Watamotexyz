package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class DraughtsDetectorTest {
    private fun small(f: Frame) = Frame.downscale(f.pixels, f.width, f.height)

    private fun play(rules: DraughtsRules, random: Random, count: Int): Pair<DraughtsBoard, DraughtsMove?> {
        var b = DraughtsBoard.start(rules, true)
        var last: DraughtsMove? = null
        repeat(count) {
            last = b.moves().ifEmpty { return b to last }.random(random)
            b = b.after(last!!)
        }
        return b to last
    }

    @Test
    fun readsBoards() {
        val random = Random(8)
        for (rules in DraughtsRules.values()) for ((width, height) in listOf(720 to 1640, 1080 to 2340, 1440 to 3120)) for (me in listOf(1, -1)) repeat(6) { round ->
            val (board, last) = if (round == 0) DraughtsBoard.start(rules, true) to null else play(rules, random, 1 + random.nextInt(90))
            val mine = (0 until rules.squares).filter { board[it] > 0 }
            val free = (0 until rules.squares).filter { board[it] == 0 }.shuffled(random).take(2)
            val picture = DraughtsPicture(board, me, width, height, listOfNotNull(last?.from, last?.to), mine.randomOrNull(random) ?: -1, free, crown = listOf(0xecc8a8, 0xf0e0b0, 0xffffff)[round % 3])
            val f = small(picture.draw())
            val what = "$rules, $width, me $me\n$board"
            val g = DraughtsDetector.find(f)
            assertNotNull(what, g)
            assertEquals(what, rules.size, g!!.size)
            assertTrue(what, abs(g.left * 2 - picture.grid.left) < 2 && abs(g.top * 2 - picture.grid.top) < 2)
            val s = DraughtsDetector.read(f, g)!!
            assertTrue("$what: unclear ${s.unclear}", s.unclear.isEmpty())
            for (i in s.squares.indices) assertEquals("$what: square $i", board[i] * me, s.squares[i])
            assertEquals(what, if (round == 0) me else 0, s.starts)
            if (round == 0) assertEquals(what, me, s.guess(false))
            if (last != null && mine.none { it == last.to } && last.from != last.to) assertEquals(what, setOf(last.from, last.to), s.marks.toSet())
        }
    }

    @Test
    fun knowsWhoseTurnItIs() {
        for (rules in DraughtsRules.values()) for (isMine in listOf(true, false)) {
            val f = small(DraughtsPicture(DraughtsBoard.start(rules, true), 1, isMyTurn = isMine, hasHeader = false).draw())
            assertEquals(isMine, DraughtsDetector.isMyTurn(f, DraughtsDetector.find(f)!!))
        }
    }

    /** Both games have the same board. */
    @Test
    fun chessIsNotDraughts() {
        val random = java.util.Random(2)
        for (moves in listOf(0, 10, 40, 80, 120)) {
            val b = ChessBoard.start()
            for (i in 0 until moves) b.legalMoves().let { if (it.isNotEmpty()) b.play(it[random.nextInt(it.size)]) }
            val f = small(ChessPicture(b, 1, ChessPicture.WOOD).draw())
            assertNotNull(ChessDetector.find(f))
            assertNull("after $moves moves", DraughtsDetector.find(f))
        }
    }
}
