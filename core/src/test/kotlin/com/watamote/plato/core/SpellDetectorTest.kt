package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import kotlin.random.Random

/** Boards drawn like those of the game, with the letters of [OpenSansLetters]. */
class SpellDetectorTest {
    private val widths = listOf(720, 1080, 1440)

    private fun row(guess: String, secret: String) = SpellRow(guess, SpellRules.colors(SpellWords.pack(guess)!!, SpellWords.pack(secret)!!))

    private val grids = listOf(
        listOf(row("POULE", "LOGER"), row("JOKER", "LOGER"), row("LOGER", "LOGER")), listOf(row("WHISK", "QUICK")), emptyList(),
        listOf("AVOIR", "BEFFE", "GYMNA", "DUVET", "ZZXQX", "MAGOT").map { row(it, "MAGIE") }
    )

    private fun small(f: Frame) = Frame.downscale(f.pixels, f.width, f.height)

    private fun under(f: Frame, top: Int) = Frame(f.width, f.height - top, f.pixels.copyOfRange(top * f.width, f.pixels.size))

    @Test
    fun readsTheGrids() {
        for (width in widths) for (down in listOf(0, 37)) for (selected in listOf(-1, 1, 2)) {
            val sharp = SpellPicture(width, down = down).grids(grids, selected).scores(125, 90).frame()
            val frame = small(sharp)
            val layout = SpellDetector.find(frame)!!
            assertEquals("$width $down", 238.75f + down / 2f, layout.top, 1.2f)
            assertEquals(listOf(3, 1, 0, 6), SpellDetector.guesses(frame, layout))
            assertEquals(selected, SpellDetector.selected(frame, layout))
            val large = layout.scaled(width / 360f)
            val read = SpellDetector.read(sharp, large)
            assertTrue(read.all { it.isReady })
            assertEquals(grids, read.map { it.rows })
            assertEquals(listOf(true, false, false, true), read.map { it.isClosed })
            assertEquals(125 to 90, SpellDetector.scores(sharp, large))
        }
    }

    @Test
    fun seesUnderOurDrawing() {
        for (width in widths) for (grid in 0..3) for (selected in listOf(-1, grid)) {
            val frame = small(SpellPicture(width).grids(grids, selected).advice(grid).frame())
            val layout = SpellDetector.find(frame)!!
            assertEquals(listOf(3, 1, 0, 6), SpellDetector.guesses(frame, layout))
            assertEquals(selected, SpellDetector.selected(frame, layout))
        }
    }

    @Test
    fun readsEveryLetter() {
        for (width in widths) for (colors in listOf(0, 31, 31 shl 5)) {
            val rows = ("ABCDEFGHIJKLMNOPQRSTUVWXYZÑNÑA").chunked(5).map { SpellRow(it, colors) }
            val sharp = SpellPicture(width).grids(listOf(emptyList(), rows, emptyList(), emptyList())).frame()
            val layout = SpellDetector.find(small(sharp))!!.scaled(width / 360f)
            val read = SpellDetector.read(sharp, layout)[1].rows
            // Nothing follows a word that was found.
            assertEquals(rows, read)
        }
    }

    @Test
    fun readsTheKeyboard() {
        val keyboards = mapOf(
            listOf("AZERTYUIOP", "QSDFGHJKLM", "WXCVBN") to SpellLanguage.FRENCH, listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM") to null,
            listOf("QWERTYUIOP", "ASDFGHJKLÑ", "ZXCVBNM") to SpellLanguage.SPANISH
        )
        for (width in widths) for ((rows, language) in keyboards) for (color in listOf(Color(101, 112, 134), Color(52, 60, 74), Color(55, 182, 155))) {
            val sharp = SpellPicture(width).grids(List(4) { emptyList() }, 2, "TAB").keyboard(rows, color).frame()
            val layout = SpellDetector.find(small(sharp))!!.scaled(width / 360f)
            assertEquals("TAB", SpellDetector.typed(sharp, layout, 2, 0))
            val top = (layout.bottom + SpellLayout.BELOW_GRIDS * layout.unit).toInt()
            val keyboard = SpellDetector.keyboard(under(sharp, top), layout.unit)!!
            assertEquals(rows.sumOf { it.length }, keyboard.keys.size)
            assertEquals(language, keyboard.language)
            val t = keyboard.keys['T']!!
            assertEquals(360 - 5 * 68.7f + 4 + 4 * 68.7f + 30, (t.left + t.right) / 2f * 720 / width, 2f)
            assertTrue(keyboard.ok!!.right <= keyboard.keys[rows[2][0]]!!.left)
        }
    }

    @Test
    fun waitsForAllTheLetters() {
        val sharp = SpellPicture(720).grids(grids).frame()
        val layout = SpellDetector.find(small(sharp))!!
        // The last letter of a guess is not there yet.
        val cell = layout.scaled(2f).cell(1, 0, 4)
        for (y in cell.top - 2..cell.bottom + 2) for (x in cell.left - 2..cell.right + 2) sharp.pixels[y * 720 + x] = argb(28, 39, 45)
        assertNotNull(SpellDetector.find(small(sharp)))
        assertFalse(SpellDetector.read(sharp, layout.scaled(2f))[1].isReady)
    }

    @Test
    fun neverReadsAnotherWord() {
        val words = SpellWords.of(SpellLanguage.FRENCH)
        val clean = SpellPicture(720).grids(listOf(emptyList(), emptyList(), emptyList(), listOf(row("AVOIR", "MAGIE")))).frame()
        val layout = SpellDetector.find(small(clean))!!.scaled(2f)
        val random = Random(1)
        var read = 0
        repeat(300) {
            // A spot on a letter.
            val sharp = Frame(clean.width, clean.height, clean.pixels.copyOf())
            val cell = layout.cell(3, 0, random.nextInt(5))
            val x0 = cell.left + random.nextInt(12, 34)
            val y0 = cell.top + random.nextInt(12, 34)
            val color = if (random.nextBoolean()) argb(101, 112, 134) else argb(255, 255, 255)
            for (y in y0..y0 + 2) for (x in x0..x0 + 2) sharp.pixels[y * 720 + x] = color
            val grid = SpellDetector.read(sharp, layout, words)[3]
            if (!grid.isReady) return@repeat
            assertEquals("AVOIR", grid.rows.single().word)
            read++
        }
        assertTrue("$read", read > 270)
    }

    @Test
    fun ignoresOtherScreens() {
        for (color in listOf(0x131A20, 0x65707A, 0xFFCA62, 0xFFFFFF)) assertNull(SpellDetector.find(Frame(360, 820, IntArray(360 * 820) { color })))
        // Tiles without space between them.
        assertNull(SpellDetector.find(Frame(360, 820, IntArray(360 * 820) { if ((it % 360 / 27 + it / 360 / 27) % 2 == 0) 0x6F7086 else 0xFFCA62 })))
        assertNotNull(SpellDetector.find(small(SpellPicture(720).grids(List(4) { emptyList() }).frame())))
    }
}
