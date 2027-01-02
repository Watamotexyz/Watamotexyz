package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage

/** Boards drawn like those of the game, with the letters of [OpenSansLetters]. */
class WordDetectorTest {
    private val yellow = Color(0xF4FDAE)

    private fun board(columns: Int, letters: String, bonus: Int, lit: List<Int> = emptyList()): Frame {
        val image = BufferedImage(720, 1640, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.paint = java.awt.GradientPaint(0f, 0f, Color(0xFFA559), 0f, 1640f, Color(0xFE6C79))
        g.fillRect(0, 0, 720, 1640)
        val pitch = if (columns == 5) 136.7f else 171f
        val r = pitch * 0.373f
        fun x(t: Int) = 360 + (t % columns - (columns - 1) / 2f) * pitch
        fun y(t: Int) = 819 + (t / columns - (columns - 1) / 2f) * pitch
        fun disc(x: Float, y: Float, r: Float) = g.fillOval((x - r).toInt(), (y - r).toInt(), (2 * r).toInt(), (2 * r).toInt())
        for ((t, letter) in letters.withIndex()) {
            g.color = Color(if (t == bonus) 0x4EC5C3 else 0x9BC5DB)
            disc(x(t), y(t) + 5, r)
            g.color = if (t in lit) yellow else if (t == bonus) Color(0x7FFEE0) else Color.WHITE
            disc(x(t), y(t) - 5, r)
            // These two go below the line.
            val tail = if (letter in "JQ") 0.28f * r else 0f
            glyph(g, letter, x(t), y(t) - 0.08f * r + tail / 2, r + tail, if (t == bonus) 0x6A77BB else 0x000000)
        }
        return Frame(720, 1640, image.getRGB(0, 0, 720, 1640, null, 0, 720))
    }

    private fun glyph(g: Graphics2D, letter: Char, x: Float, y: Float, height: Float, color: Int) {
        // Those are centered around zero.
        val cells = OpenSansLetters.CAPITALS[letter - 'A'].let { all -> FloatArray(all.size) { (all[it] - all.min()) / (all.max() - all.min()) } }
        val rows = cells.size / OpenSansLetters.COLUMNS
        val small = BufferedImage(OpenSansLetters.COLUMNS + 2, rows + 2, BufferedImage.TYPE_INT_ARGB)
        for (i in cells.indices) {
            small.setRGB(1 + i % OpenSansLetters.COLUMNS, 1 + i / OpenSansLetters.COLUMNS, ((cells[i] * 255).toInt() shl 24) or color)
        }
        val cell = height / rows
        val w = small.width * cell
        val h = small.height * cell
        g.drawImage(small, (x - w / 2).toInt(), (y - h / 2).toInt(), w.toInt(), h.toInt(), null)
    }

    private fun small(f: Frame) = Frame.downscale(f.pixels, f.width, f.height)

    @Test
    fun readsTheLetters() {
        for ((columns, letters) in listOf(4 to "ABCDEFGHIJKLMNOP", 4 to "KLMNOPQRSTUVWXYZ", 5 to "ZYXWVUTSRQPONMLKJIHGFEDCB")) {
            val sharp = board(columns, letters, 3)
            val grid = WordDetector.find(small(sharp))
            assertEquals(columns, grid?.columns)
            for (y in -2..2) for (x in -2..2) {
                val read = WordDetector.read(sharp, grid!!.scaled(2f).from(x, y))
                assertEquals(letters, read?.tiles?.joinToString(""))
                assertEquals(3, read?.bonus)
            }
        }
    }

    /** See [SharedScreen]. */
    @Test
    fun readsASharedScreen() {
        for ((i, board) in listOf(4 to "ABCDEFGHIJKLMNOP", 4 to "KLMNOPQRSTUVWXYZ", 5 to "ZYXWVUTSRQPONMLKJIHGFEDCB").withIndex()) {
            val sharp = SharedScreen.of(board(board.first, board.second, 3), down = 20 * i)
            val grid = WordDetector.find(small(sharp))
            assertEquals(board.first, grid?.columns)
            val read = WordDetector.read(sharp, grid!!.scaled(2f))
            assertEquals(board.second, read?.tiles?.joinToString(""))
            assertEquals(3, read?.bonus)
        }
    }

    @Test
    fun seesTheFinger() {
        val before = small(board(4, "HUNIGJTZSDPTCIHU", 0))
        val grid = WordDetector.find(before)!!
        val look = WordDetector.look(before, grid)!!
        assertEquals(emptyList<Int>(), WordDetector.lit(before, grid, look))
        val traced = small(board(4, "HUNIGJTZSDPTCIHU", 0, listOf(0, 1, 6)))
        assertEquals(listOf(0, 1, 6), WordDetector.lit(traced, grid, look))
        assertTrue(WordDetector.isSame(traced, grid, look))
        assertFalse(WordDetector.isSame(small(board(4, "LCEHNIRAANEEZHLP", 12)), grid, look))
    }

    @Test
    fun ignoresOtherScreens() {
        val empty = Frame(360, 820, IntArray(360 * 820) { 0xFFA559 })
        assertNull(WordDetector.find(empty))
        // Round pieces without letters.
        assertNull(WordDetector.find(small(board(4, "", -1))))
        assertNotNull(WordDetector.find(small(board(4, "HUNIGJTZSDPTCIHU", -1))))
    }
}
