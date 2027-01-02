package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChessSearchTest {
    private fun think(fen: String, ms: Long = 1500, depth: Int = 40) = ChessSearch().think(ChessBoard.parse(fen)!!, Budget.ofMillis(ms), depth)!!

    @Test
    fun findsWhatWins() {
        // Mate in one, two and three, then a queen to take with a fork.
        for ((fen, move, mate) in listOf(
            Triple("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", "d1d8", 1),
            Triple("r1bq2r1/b4pk1/p1pp1p2/1p2pP2/1P2P1PB/3P4/1PPQ2P1/R3K2R w KQ - 0 1", "d2h6", 2),
            Triple("r5rk/5p1p/5R2/4B3/8/8/7P/7K w - - 0 1", "f6a6", 3),
            Triple("q3k3/8/8/1N6/8/8/P7/4K3 w - - 0 1", "b5c7", 0)
        )) {
            val found = think(fen)
            assertEquals(fen, move, Chess.text(found.moves[0]))
            if (mate > 0) assertEquals(fen, mate, found.mateIn) else assertTrue(found.score > 0)
        }
    }

    @Test
    fun beatsSomeoneWhoPlaysAtRandom() {
        repeat(4) { game ->
            val random = Random(game)
            val board = ChessBoard.start()
            val side = if (game % 2 == 0) Chess.WHITE else Chess.BLACK
            val search = ChessSearch()
            while (board.played < 200 && board.repetitions() < 2) {
                val legal = board.legalMoves()
                if (legal.isEmpty()) break
                val move = if (board.side == side) search.think(board, Budget.ofMillis(60))!!.moves[0] else legal.random(random)
                assertTrue(board.fen(), move in legal)
                board.play(move)
            }
            assertTrue("game $game: $board", board.legalMoves().isEmpty() && board.isCheck && board.side != side)
        }
    }

    @Test
    fun stopsInTime() {
        val board = ChessBoard.parse("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")!!
        val before = board.fen()
        val search = ChessSearch()
        assertEquals(4, search.think(board, Budget.ofMillis(20_000), mostDepth = 4)!!.depth)
        val start = System.nanoTime()
        assertTrue(board.isLegal(search.think(board, Budget.ofMillis(200))!!.moves[0]))
        // Even when this computer has a lot of other things to do.
        assertTrue((System.nanoTime() - start) / 1_000_000 < 1500)
        assertEquals(before, board.fen())
    }
}
