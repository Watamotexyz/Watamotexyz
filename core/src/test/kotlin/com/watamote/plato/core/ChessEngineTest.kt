package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import java.util.concurrent.Executors

/** With the real program, when `tools/build_stockfish.sh host` has built it for this computer. */
class ChessEngineTest {
    private val program = File("build/stockfish").takeIf { it.canExecute() } ?: File("core/build/stockfish")

    private fun engine(): ChessEngine {
        assumeTrue("run tools/build_stockfish.sh host first", program.canExecute())
        return ChessEngine(listOf(program.path), 1)
    }

    private fun now() = System.nanoTime() / 1_000_000

    private val background = Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }
    private fun brain() = ChessBrain(engine()) { background.execute(it) }

    @Test
    fun answers() {
        val engine = engine()
        val mate = engine.think(ChessBoard.parse("r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4")!!, 1000)!!
        assertEquals("h5f7", Chess.text(mate.moves[0]))
        assertEquals(1, mate.mateIn)
        // It does not think for longer than needed, and what it thinks about in the meantime stops at once.
        val board = ChessBoard.start()
        engine.prepare(board, 10_000)
        Thread.sleep(100)
        val start = now()
        board.play(Chess.parse("e2e4")!!)
        val line = engine.think(board, 300)!!
        assertTrue("${now() - start} ms", now() - start < 2500)
        assertTrue(board.isLegal(line.moves[0]))
        assertTrue("depth ${line.depth}", line.depth > 5)
        engine.close()
    }

    @Test
    fun startsAgainWhenItIsGone() {
        val engine = engine()
        assertNotNull(engine.think(ChessBoard.start(), 50))
        repeat(5) {
            engine.close()
            assertNotNull(engine.think(ChessBoard.start(), 50))
        }
        engine.close()
    }

    @Test
    fun anyOtherProgramIsNoUse() {
        for (command in listOf("/nowhere/at/all", "/bin/true", "/bin/cat")) {
            val engine = ChessEngine(listOf(command), 1)
            val before = now()
            repeat(4) { assertNull(engine.think(ChessBoard.start(), 50)) }
            assertFalse(engine.isUsable)
            assertTrue("$command took ${now() - before} ms", now() - before < 15_000)
            // There is an answer in any case.
            val advice = ChessBrain(engine) { it() }.advise(ChessBoard.parse("6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1")!!, 200)!!
            assertEquals("a1a8", Chess.text(advice.move))
            assertFalse(advice.isStrong)
        }
    }

    @Test
    fun knowsWhatItWins() {
        val brain = brain()
        // The knight takes the rook after a fork.
        val fork = brain.advise(ChessBoard.parse("r3k3/ppp2ppp/8/3N4/8/8/PPP2PPP/4K3 w - - 0 1")!!, 300)!!
        assertEquals("d5c7", Chess.text(fork.move))
        assertTrue("${fork.gain}", fork.gain >= 5)
        val only = brain.advise(ChessBoard.parse("k7/8/8/8/8/8/5q2/7K b - - 0 1")!!, 300)!!
        assertTrue(only.mateIn > 0 || only.score > 500)
        assertNull(brain.advise(ChessBoard.parse("R5k1/5ppp/8/8/8/8/8/6K1 b - - 0 1")!!, 300))
        brain.close()
    }

    /** Against a program that is already better than most people, with the time of a fast game. */
    @Test
    fun winsGames() {
        val brain = brain()
        val other = ChessSearch()
        val random = Random(3)
        repeat(4) { game ->
            val me = if (game % 2 == 0) Chess.WHITE else Chess.BLACK
            val board = ChessBoard.start()
            // Not the same game every time.
            repeat(2) { board.legalMoves().let { board.play(it[random.nextInt(it.size)]) } }
            while (board.legalMoves().isNotEmpty() && board.quiet < 100 && board.repetitions() < 2 && !board.isDead()) {
                val move = if (board.side == me) brain.advise(board, 60)!!.move else other.think(board, Budget.ofMillis(40))!!.moves[0]
                assertTrue(board.isLegal(move))
                board.play(move)
                if (board.side != me) brain.expect(board)
            }
            assertTrue("game $game ends with $board after ${board.played}", board.legalMoves().isEmpty() && board.isCheck && board.side == -me)
        }
        brain.close()
    }

    /** From what the screen shows to the next move, as in the app. */
    @Test
    fun playsFromPictures() {
        val brain = brain()
        val other = ChessSearch()
        val random = Random(8)
        for (me in listOf(Chess.WHITE, Chess.BLACK)) {
            val tracker = ChessTracker()
            val board = ChessBoard.start()
            var grid: ChessGrid? = null
            var time = 0L
            var last = 0
            while (board.legalMoves().isNotEmpty() && board.played < 160) {
                val isMine = board.side == me
                // Their moves are only seen at my turn, half of the time.
                if (isMine || random.nextBoolean()) {
                    val sharp = ChessPicture(board, me, ChessPicture.WOOD, lastMove = last, isMyTurn = isMine).draw()
                    val frame = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
                    val found = ChessDetector.find(frame, grid)!!
                    assertTrue(grid == null || found === grid)
                    grid = found
                    val sight = ChessDetector.read(sharp, ChessDetector.adjust(sharp, found.scaled(2f)), ChessDetector.mySide(sharp, 720, true))!!
                    var state = tracker.see(sight, SceneDetector.detectTurn(frame) != null, time)
                    while (state == ChessTracker.State.MOVING && time < 1_000_000) {
                        time += 60
                        state = tracker.see(sight, isMine, time)
                    }
                    assertEquals(if (isMine) ChessTracker.State.MINE else ChessTracker.State.THEIRS, state)
                    assertEquals("$board and ${tracker.board}", board.key, tracker.board!!.key)
                }
                last = if (isMine) brain.advise(tracker.board!!, 40)!!.move else other.think(board, Budget.ofMillis(20))!!.moves[0]
                board.play(last)
                time += 1000
            }
            assertTrue("$board", board.legalMoves().isEmpty() && board.isCheck && board.side == -me)
        }
        brain.close()
    }

    /** What they play is expected, and the answer to it is there at once. */
    @Test
    fun answersAreReady() {
        val brain = brain()
        val engine = engine()
        val board = ChessBoard.start()
        var ready = 0
        var longest = 0L
        for (i in 0 until 16) {
            val move = brain.advise(board, 180)!!.move
            board.play(move)
            brain.expect(board)
            Thread.sleep(900)
            board.play(engine.think(board, 30)!!.moves[0])
            val start = now()
            val advice = brain.advise(board, 180)!!
            val took = now() - start
            assertTrue(advice.isStrong)
            if (took < 15) ready++
            longest = maxOf(longest, took)
        }
        assertTrue("$ready of 16, $longest ms", ready >= 10 && longest < 350)
        brain.close()
        engine.close()
    }

    /** A draw is not a win: somebody weaker has to go on. */
    @Test
    fun goesOnInsteadOfRepeating() {
        val brain = brain()
        // Both only move their kings to and fro, in a game that is even.
        val board = ChessBoard.parse("6k1/pp3ppp/8/8/8/8/PP3PPP/6K1 w - - 0 1")!!
        repeat(6) {
            val move = brain.advise(board, 60)!!.move
            board.play(move)
            assertTrue("$board comes back", board.repetitions() == 0)
            val back = board.legalMoves().filter { kotlin.math.abs(board[Chess.from(it)]) == Chess.KING }
            board.play(back.first())
        }
        brain.close()
    }
}
