package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class ChessDetectorTest {
    private val skins = listOf(
        ChessPicture.WOOD,
        ChessPicture.Skin(0xf0d9b5, 0xb58863, 0xffffff, 0x101010, mark = 0xcdd26a, grain = 0),
        ChessPicture.Skin(0xeeeed2, 0x769656, 0xf9f9f9, 0x565352, mark = 0x46a0d8, grain = 0, frame = 0x302e2b),
        ChessPicture.Skin(0xdee3e6, 0x6c88a6, 0xfafafa, 0x202020, mark = 0x8fd06a, grain = 6, frame = 0x12151a),
        ChessPicture.Skin(0xc9a0e8, 0x5b2a86, 0xffe9a8, 0x1c0f26, mark = 0x49d0c0, grain = 6)
    )

    private class Screen(val sharp: Frame) {
        val frame = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
        val found = ChessDetector.find(frame)
        val grid = found?.let { ChessDetector.adjust(sharp, it.scaled(sharp.width / 360f)) }
    }

    /** A board after some moves, and the last one. */
    private fun play(random: Random, count: Int): Pair<ChessBoard, Int> {
        val b = ChessBoard.start()
        var last = 0
        repeat(count) {
            val moves = b.legalMoves().ifEmpty { return b to last }
            // Taking often leaves more room on the board.
            last = moves.filter { b.taken(it) != 0 }.ifEmpty { moves }.let { if (random.nextInt(3) == 0) it else moves }.let { it[random.nextInt(it.size)] }
            b.play(last)
        }
        return b to last
    }

    @Test
    fun readsBoards() {
        val random = Random(11)
        for ((width, height) in listOf(720 to 1640, 1080 to 2340, 1440 to 3120, 1080 to 1920)) for (skin in skins) for (me in listOf(Chess.WHITE, Chess.BLACK)) {
            val (board, last) = play(random, 1 + random.nextInt(70))
            val top = if (height * 720 / width < 1400) 330f else 455f
            val grid = ChessGrid(if (skin.grain == 0) 1f else 20.5f, top, if (skin.grain == 0) 89.75f else 84.8f)
            val free = (0 until 64).filter { board[it] == 0 }.shuffled(random).take(3)
            val s = Screen(ChessPicture(board, me, skin, width, height, last, dots = free, grid = grid).draw())
            val what = "$width, skin ${skins.indexOf(skin)}, me $me, $board"
            assertNotNull(what, s.found)
            val unit = width / 720f
            assertTrue(what, abs(s.grid!!.left - grid.left * unit) < 2 * unit && abs(s.grid.top - grid.top * unit) < 2 * unit && abs(s.grid.pitch - grid.pitch * unit) < unit)
            assertEquals(what, me, ChessDetector.mySide(s.sharp, width, true))
            val sight = ChessDetector.read(s.sharp, s.grid, me)!!
            val wrong = (0 until 64).filter { sight.squares[it] != board[it] }.map { "${Chess.name(it)} ${board[it]} read as ${sight.squares[it]}" }
            assertTrue("$what: $wrong", wrong.isEmpty())
            // On some colors one of them can be a bit between two kinds.
            assertTrue("$what: ${sight.unclear.map { Chess.name(it) }}", sight.unclear.size <= 1)
            assertEquals(what, Chess.from(last) to Chess.to(last), sight.lastMove)
        }
    }

    @Test
    fun learnsOtherPieces() {
        val random = Random(4)
        for (colors in skins) for (me in listOf(Chess.WHITE, Chess.BLACK)) {
            val skin = ChessPicture.Skin(colors.light, colors.dark, colors.white, colors.black, colors.mark, colors.grain, colors.frame, ChessPicture.OTHER_SHAPES)
            val first = Screen(ChessPicture(ChessBoard.start(), me, skin).draw())
            for (side in listOf(me, 0)) {
                val looks = ChessDetector.learn(first.sharp, first.grid!!, side)
                assertNotNull("skin ${skins.indexOf(colors)}, me $me", looks)
                val sight = ChessDetector.read(first.sharp, first.grid, side, looks!!)!!
                assertTrue("skin ${skins.indexOf(colors)}, me $me: ${sight.squares.toList()}, unclear ${sight.unclear.map { Chess.name(it) }}", sight.isStart && sight.isSure)
                assertEquals(me, sight.mySide)
                repeat(4) {
                    val (board, last) = play(random, 10 + random.nextInt(60))
                    val s = Screen(ChessPicture(board, me, skin, lastMove = last).draw())
                    val now = ChessDetector.read(s.sharp, s.grid!!, me, looks)!!
                    val wrong = (0 until 64).filter { now.squares[it] != board[it] }.map { "${Chess.name(it)} ${board[it]} read as ${now.squares[it]}" }
                    assertTrue("skin ${skins.indexOf(colors)}, me $me, $board: $wrong", wrong.isEmpty())
                }
            }
        }
    }

    @Test
    fun earlierMovesAreNotLive() {
        for (width in listOf(720, 1080)) for (isMyTurn in listOf(true, false)) for (isLive in listOf(true, false)) {
            val s = Screen(ChessPicture(ChessBoard.start(), Chess.WHITE, ChessPicture.WOOD, width, width * 1640 / 720, isMyTurn = isMyTurn, isLive = isLive).draw())
            assertEquals(isLive, ChessDetector.isLive(s.frame, s.found!!))
            assertEquals(isMyTurn, SceneDetector.detectTurn(s.frame) != null)
        }
    }

    @Test
    fun readsTheClock() {
        for (width in listOf(720, 1080)) for ((text, seconds) in listOf("4:56" to 296, "0:07" to 7, "15:00" to 900, "1:38" to 98, "59" to 59)) for (isMyTurn in listOf(true, false)) {
            val f = ChessPicture(ChessBoard.start(), Chess.WHITE, ChessPicture.WOOD, width, width * 1640 / 720, isMyTurn = isMyTurn, clock = text).draw()
            assertEquals("$width $text", seconds, ChessDetector.clock(f, width, true))
            assertEquals(252, ChessDetector.clock(f, width, false))
        }
    }

    @Test
    fun otherPicturesAreNotBoards() {
        // The rules show smaller boards.
        for (pitch in listOf(40f, 60f, 75f)) {
            val f = ChessPicture(ChessBoard.start(), Chess.WHITE, ChessPicture.WOOD, grid = ChessGrid(360 - 4 * pitch, 300f, pitch)).draw()
            assertNull("$pitch", Screen(f).found)
        }
        val random = Random(2)
        val noise = Frame(360, 820, IntArray(360 * 820) { 0xff000000.toInt() or random.nextInt(0x1000000) })
        assertNull(ChessDetector.find(noise))
        assertNull(ChessDetector.find(Frame(360, 820, IntArray(360 * 820) { if (it % 360 / 45 % 2 == 0) -1 else 0xff000000.toInt() })))
        // And our own drawing on the board does not hide it.
        val s = Screen(ChessPicture(ChessBoard.start(), Chess.WHITE, ChessPicture.WOOD).draw())
        val drawn = s.frame.pixels.copyOf()
        val g = s.found!!
        for (i in 0 until 7 * 4) for (w in -3..3) {
            val x = (g.left + (i / 4f) * g.pitch).toInt() + w
            drawn[(g.top + (i / 4f) * g.pitch).toInt() * 360 + x.coerceIn(0, 359)] = 0xff30c060.toInt()
        }
        assertTrue(ChessDetector.find(Frame(360, s.frame.height, drawn), g) === g)
        assertFalse(ChessDetector.find(noise, g) === g)
    }
}
