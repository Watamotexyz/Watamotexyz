package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FourDetectorTest {
    private val background = argb(20, 60, 140)
    private val panel = argb(45, 110, 220)
    private val opening = argb(15, 45, 110)
    private val red = argb(230, 60, 60)
    private val yellow = argb(250, 200, 40)

    private val grid = FourGrid(7.5f, 235f, 345f, 296f)

    /** @param rows from top to bottom, 'x' for red, 'o' for yellow. */
    private fun screen(vararg rows: String, mineOnTheRight: Boolean = true): Frame {
        val pixels = IntArray(360 * 780) { background }
        fun disk(p: Pt, r: Float, color: Int) {
            for (i in pixels.indices) {
                val dx = i % 360 + 0.5f - p.x
                val dy = i / 360 + 0.5f - p.y
                if (dx * dx + dy * dy <= r * r) pixels[i] = color
            }
        }
        for (y in 235 until 531) for (x in 7 until 353) pixels[y * 360 + x] = panel
        for (r in rows.indices) for (c in 0 until 7) {
            val color = when (rows[r].getOrElse(c) { '.' }) {
                'x' -> red
                'o' -> yellow
                else -> opening
            }
            disk(grid.center(c, 5 - r), grid.cellRadius, color)
        }
        // Each player's piece next to the avatars; the pill is under mine.
        disk(Pt(263.5f, 65.7f), 8.85f, if (mineOnTheRight) red else yellow)
        disk(Pt(96.5f, 65.7f), 8.85f, if (mineOnTheRight) yellow else red)
        return Frame(360, 780, pixels)
    }

    private val turn = Turn(null, 223f, 92.5f)

    @Test
    fun readsThePiecesOfBothPlayers() {
        val frame = screen(".......", ".......", ".......", ".......", "...o...", "..xxo..")
        val found = FourDetector.findGrid(frame)
        assertNotNull(found)
        assertEquals(grid.left, found!!.left, 2f)
        assertEquals(grid.top, found.top, 2f)
        val board = FourDetector.read(frame, found, turn)
        assertEquals(FourBoard(FourSolver.bit(2, 0) or FourSolver.bit(3, 0), FourSolver.bit(4, 0) or FourSolver.bit(3, 1)), board)
    }

    /** See [SharedScreen]. */
    @Test
    fun readsASharedScreen() {
        for (down in listOf(0, 26, 60)) {
            val frame = SharedScreen.ofFrame(screen(".......", ".......", "...x...", "...o...", "..xxo..", ".ooxxo."), down)
            val found = FourDetector.findGrid(frame)
            assertNotNull("$down", found)
            fun pieces(vararg at: Pair<Int, Int>) = at.fold(0L) { all, (c, r) -> all or FourSolver.bit(c, r) }
            val board = FourDetector.read(frame, found!!, turn.copy(y = turn.y + down / 2f))
            assertEquals("$down", FourBoard(pieces(3 to 3, 2 to 1, 3 to 1, 3 to 0, 4 to 0), pieces(3 to 2, 4 to 1, 1 to 0, 2 to 0, 5 to 0)), board)
        }
    }

    @Test
    fun sidesFollowTheHeader() {
        val frame = screen(".......", ".......", ".......", ".......", ".......", "...x...", mineOnTheRight = false)
        val board = FourDetector.read(frame, FourDetector.findGrid(frame)!!, turn)
        assertEquals(FourBoard(0L, FourSolver.bit(3, 0)), board)
    }

    @Test
    fun waitsWhileAPieceIsFallingOrItIsNotMyTurn() {
        val falling = screen(".......", ".......", "...o...", ".......", ".......", ".......")
        assertNull(FourDetector.read(falling, FourDetector.findGrid(falling)!!, turn))
        val theirs = screen(".......", ".......", ".......", ".......", ".......", "...x...")
        assertNull(FourDetector.read(theirs, FourDetector.findGrid(theirs)!!, turn))
    }

    @Test
    fun otherScreensHaveNoGrid() {
        assertNull(FourDetector.findGrid(Frame(360, 780, IntArray(360 * 780) { background })))
    }
}
