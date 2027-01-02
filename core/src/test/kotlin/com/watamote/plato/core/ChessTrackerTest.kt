package com.watamote.plato.core

import com.watamote.plato.core.ChessTracker.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ChessTrackerTest {
    private val tracker = ChessTracker()
    private var time = 0L

    private fun sight(board: ChessBoard, me: Int, marks: List<Int> = emptyList(), unclear: Set<Int> = emptySet()) =
        ChessSight(board.pieces(), marks, me, unclear)

    /** What the tracker says when the screen stays like that for a while. */
    private fun show(s: ChessSight, isMyTurn: Boolean, millis: Long = 180): State {
        var state = State.MOVING
        val end = time + millis
        while (time <= end) {
            state = tracker.see(s, isMyTurn, time)
            time += 60
        }
        return state
    }

    private fun ChessBoard.playAll(text: String) = apply { text.split(' ').filter { it.isNotEmpty() }.forEach { play(Chess.parse(it)!!) } }

    @Test
    fun followsWholeGames() {
        val random = Random(5)
        repeat(30) { game ->
            val me = if (game % 2 == 0) Chess.WHITE else Chess.BLACK
            val real = ChessBoard.start()
            show(sight(real, me), me == Chess.WHITE)
            var missed = 0
            for (i in 0 until 150) {
                val moves = real.legalMoves()
                if (moves.isEmpty() || real.quiet >= 100) break
                real.play(moves[random.nextInt(moves.size)])
                // Sometimes two moves go by before we look again.
                if (missed < 1 && random.nextInt(4) == 0) {
                    missed++
                    continue
                }
                missed = 0
                val state = show(sight(real, me), real.side == me)
                assertEquals("$real after ${real.moves().takeLast(4).map { Chess.text(it) }} tracked as ${tracker.board} after ${tracker.board!!.moves().takeLast(2).map { Chess.text(it) }}", if (real.side == me) State.MINE else State.THEIRS, state)
                // All but the counters: two missed moves can have been played in another order.
                assertEquals("$real and ${tracker.board}", real.key, tracker.board!!.key)
            }
        }
    }

    @Test
    fun threeMovesMissed() {
        val real = ChessBoard.start()
        show(sight(real, Chess.BLACK), false)
        real.playAll("e2e4 e7e5 g1f3")
        assertEquals(State.MINE, show(sight(real, Chess.BLACK), true))
        assertEquals(real.key, tracker.board!!.key)
    }

    @Test
    fun castlingIsLostForGood() {
        val real = ChessBoard.start()
        show(sight(real, Chess.WHITE), true)
        for (move in listOf("e2e4", "e7e5", "e1e2", "e8e7", "e2e1", "e7e8")) {
            real.playAll(move)
            show(sight(real, Chess.WHITE), real.side == Chess.WHITE)
        }
        assertEquals(0, tracker.board!!.castling)
        // Somebody who only sees it now cannot know.
        val late = ChessTracker()
        for (t in 0L..900L step 60) late.see(sight(real, Chess.WHITE), true, t)
        assertEquals(15, late.board!!.castling)
    }

    @Test
    fun startsInTheMiddle() {
        val real = ChessBoard.start().playAll("e2e4 a7a6 e4e5 d7d5")
        val marks = listOf(Chess.parse("d7d5")!!.let { Chess.from(it) }, Chess.parse("d7d5")!!.let { Chess.to(it) })
        assertEquals(State.MOVING, show(sight(real, Chess.WHITE, marks), true))
        assertEquals(State.MINE, show(sight(real, Chess.WHITE, marks), true, 600))
        // The pawn that just jumped can be taken in passing.
        assertTrue(tracker.board!!.isLegal(Chess.parse("e5d6")!!))
        real.playAll("e5d6")
        assertEquals(State.THEIRS, show(sight(real, Chess.WHITE), false))
        assertEquals(real.pieces().toList(), tracker.board!!.pieces().toList())
    }

    @Test
    fun theHeaderIsLate() {
        val real = ChessBoard.start()
        assertEquals(State.MINE, show(sight(real, Chess.WHITE), true))
        // I just played, and the header still says that it is my turn.
        real.playAll("e2e4")
        assertEquals(State.MOVING, show(sight(real, Chess.WHITE), true, 1000))
        assertEquals(State.THEIRS, show(sight(real, Chess.WHITE), false))
        // It is my turn again before their piece has moved.
        assertEquals(State.MOVING, show(sight(real, Chess.WHITE), true, 1000))
        real.playAll("c7c5")
        assertEquals(State.MINE, show(sight(real, Chess.WHITE), true))
        assertEquals(real.fen(), tracker.board!!.fen())
    }

    @Test
    fun waitsForAPieceOnItsWay() {
        val real = ChessBoard.start().playAll("e2e4 e7e5 g1f3 b8c6 f1c4")
        show(sight(real, Chess.WHITE), false, 600)
        // Their queen goes from d8 to h4, over e7.
        val over = real.copy().playAll("d8e7")
        assertEquals(State.MOVING, show(sight(over, Chess.WHITE), true, 30))
        real.playAll("d8h4")
        assertEquals(State.MINE, show(sight(real, Chess.WHITE), true))
        assertEquals("d8h4", Chess.text(tracker.board!!.moves().last()))
    }

    @Test
    fun promotionToAnything() {
        for (piece in "qrbn") {
            val t = ChessTracker()
            val real = ChessBoard.parse("8/P6k/8/8/8/8/8/K7 w - - 0 1")!!
            for (at in 0L..900L step 60) t.see(sight(real, Chess.BLACK), false, at)
            real.playAll("a7a8$piece")
            for (at in 1000L..1900L step 60) t.see(sight(real, Chess.BLACK), true, at)
            assertEquals(real.fen(), t.board!!.fen())
        }
    }

    @Test
    fun aPieceThatIsHardToTell() {
        val real = ChessBoard.start()
        show(sight(real, Chess.WHITE), true)
        real.playAll("g1f3 b8c6")
        // The knight on c6 looks like a bishop, and something shines on e8.
        val seen = real.pieces().also { it[Chess.parse("b8c6")!!.let(Chess::to)] = -Chess.BISHOP }
        val s = ChessSight(seen, emptyList(), Chess.WHITE, setOf(Chess.square(4, 7)))
        assertEquals(State.MOVING, show(s, true))
        assertEquals(State.MINE, show(s, true, 600))
        assertEquals(real.fen(), tracker.board!!.fen())
    }

    @Test
    fun anotherGame() {
        val real = ChessBoard.start().playAll("e2e4 e7e5 g1f3")
        show(sight(real, Chess.BLACK), true, 600)
        assertNotNull(tracker.board)
        assertEquals(State.MINE, show(sight(ChessBoard.start(), Chess.WHITE), true))
        assertEquals(Chess.START, tracker.board!!.fen())
        // Never an advice for black before white has played.
        assertEquals(State.MOVING, show(sight(ChessBoard.start(), Chess.BLACK), true, 5000))
    }

    @Test
    fun unreadable() {
        val real = ChessBoard.start().playAll("e2e4 e7e5 g1f3")
        val s = sight(real, Chess.BLACK, unclear = setOf(0, 1, 2, 3, 4))
        assertEquals(State.MOVING, show(s, true, 1000))
        assertEquals(State.LOST, show(s, true, 4000))
    }
}
