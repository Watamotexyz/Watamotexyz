package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChessTest {
    /** How many games there are of that many half moves: known for these positions. */
    private fun count(board: ChessBoard, depth: Int): Long {
        val moves = board.legalMoves()
        if (depth == 1) return moves.size.toLong()
        var sum = 0L
        for (m in moves) {
            board.play(m)
            sum += count(board, depth - 1)
            board.undo()
        }
        return sum
    }

    @Test
    fun knowsAllTheMoves() {
        for ((fen, counts) in listOf(
            Chess.START to listOf(20L, 400L, 8902L, 197281L),
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1" to listOf(48L, 2039L, 97862L),
            "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1" to listOf(14L, 191L, 2812L, 43238L),
            "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1" to listOf(6L, 264L, 9467L, 422333L),
            "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8" to listOf(44L, 1486L, 62379L),
            "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10" to listOf(46L, 2079L, 89890L)
        )) {
            val board = ChessBoard.parse(fen)!!
            for ((i, expected) in counts.withIndex()) assertEquals("$fen at ${i + 1}", expected, count(board, i + 1))
            assertEquals(ChessBoard.parse(fen)!!.fen(), board.fen())
        }
    }

    @Test
    fun takesBackEverything() {
        val random = Random(4)
        repeat(60) {
            val board = ChessBoard.start()
            val seen = ArrayList<Pair<String, Long>>()
            while (board.played < 200) {
                seen.add(board.fen() to board.key)
                // The same position reached in another way has the same key.
                val again = ChessBoard.parse(board.fen())!!
                assertEquals(board.fen(), again.fen())
                assertEquals(board.fen(), again.key, board.key)
                val move = board.legalMoves().randomOrNull(random) ?: break
                assertEquals(move, Chess.parse(Chess.text(move)))
                board.play(move)
            }
            while (board.played > 0) {
                board.undo()
                val (fen, key) = seen[board.played]
                assertEquals(fen, board.fen())
                assertEquals(key, board.key)
            }
        }
    }

    @Test
    fun knowsTheEndOfTheGame() {
        fun ChessBoard.playAll(moves: String) = moves.split(' ').forEach { m ->
            val move = Chess.parse(m)!!
            assertTrue(m, isLegal(move))
            play(move)
        }
        val mate = ChessBoard.start().apply { playAll("f2f3 e7e5 g2g4 d8h4") }
        assertTrue(mate.isCheck && mate.legalMoves().isEmpty())
        val stuck = ChessBoard.parse("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1")!!
        assertTrue(!stuck.isCheck && stuck.legalMoves().isEmpty())
        val again = ChessBoard.start().apply { playAll("g1f3 g8f6 f3g1 f6g8 g1f3 g8f6 f3g1 f6g8") }
        assertEquals(2, again.repetitions())
        assertTrue(ChessBoard.parse("8/8/4k3/8/4K3/8/8/N7 w - - 0 1")!!.isDead())
        assertFalse(ChessBoard.parse("8/8/4k3/8/4K3/8/P7/N7 w - - 0 1")!!.isDead())
        // En passant only when a pawn is there to do it.
        assertEquals("-", ChessBoard.start().apply { playAll("e2e4") }.fen().split(' ')[3])
        assertEquals("d6", ChessBoard.start().apply { playAll("e2e4 a7a6 e4e5 d7d5") }.fen().split(' ')[3])
    }

    @Test
    fun refusesWhatCannotBe() {
        assertNotNull(ChessBoard.parse("4k3/8/8/8/8/8/8/4K3 w - - 0 1"))
        assertNull(ChessBoard.parse("4k3/8/8/8/8/8/8/8 w - - 0 1"))
        assertNull(ChessBoard.parse("4k3/8/8/8/8/8/8/4K2P w - - 0 1"))
        assertNull("black is in check and white plays", ChessBoard.parse("4k3/8/8/8/8/8/8/4RK2 w - - 0 1"))
        assertEquals("rights that make no sense", "-", ChessBoard.parse("4k2r/8/8/8/8/8/8/R4K2 w KQ - 0 1")!!.fen().split(' ')[2])
        for (text in listOf("", "e2", "e2e9", "i2e4", "e7e8x", "e7e8k")) assertNull(text, Chess.parse(text))
    }
}
