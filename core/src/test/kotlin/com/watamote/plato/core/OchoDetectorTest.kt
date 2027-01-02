package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class OchoDetectorTest {
    /** Like the app: finds the pile in a small picture, then reads the whole screen. */
    private fun read(sharp: Frame): Pair<OchoTable, OchoSight?>? {
        val f = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
        val table = OchoDetector.find(f) ?: return null
        return table to OchoDetector.read(sharp, table.scaled(sharp.width / f.width.toFloat()))
    }

    /** Those that have no symbol in the corner are only known from real screenshots. */
    private val cards = OchoSymbols.ALL.map { it.first }.toSet().let { known -> (0 until Ocho.CARDS).filter { Ocho.kindOf(it) in known } }

    @Test
    fun readsEverything() {
        for (seed in 0 until 60) {
            val random = Random(seed)
            val hand = List(random.nextInt(1, 13)) { cards.random(random) }
            val lit = hand.indices.filter { random.nextInt(3) == 0 }.toSet()
            val others = List(random.nextInt(1, 4)) { random.nextInt(1, 22) }
            val top = cards.random(random)
            val isMine = random.nextInt(4) != 0
            val (width, height, shift) = listOf(Triple(720, 1640, 0f), Triple(1080, 2400, -20f), Triple(1080, 2160, -90f), Triple(1440, 3200, 0f)).random(random)
            val isClockwise = random.nextBoolean()
            val picture = OchoPicture(top, hand, lit, others, isClockwise, isMine, width, height, shift).draw()
            System.getProperty("plato.out")?.let { out ->
                val image = java.awt.image.BufferedImage(width, height, 1).apply { setRGB(0, 0, width, height, picture.pixels, 0, width) }
                javax.imageio.ImageIO.write(image, "png", java.io.File(out, "ocho$seed.png"))
            }
            val found = read(picture)
            val about = "table $seed, $width x $height"
            assertNotNull(about, found)
            val (table, sight) = found!!
            assertEquals(about, isMine, table.isMyTurn)
            assertNotNull("$about: ${Ocho.name(top)}, ${hand.map(Ocho::name)}", sight)
            assertEquals(about, Ocho.name(top), Ocho.name(sight!!.top.card))
            assertEquals(about, hand.map(Ocho::name), sight.hand.map { Ocho.name(it.card) })
            assertEquals(about, lit.toList(), sight.hand.indices.filter { sight.hand[it].isLit })
            assertEquals(about, others, sight.others.map { it.cards })
            assertEquals(about, isClockwise, sight.isClockwise)
        }
    }

    @Test
    fun isNotAnotherGame() {
        val nobody = IntArray(Bankroll.count) { -1 }
        val bank = BankrollPicture(intArrayOf(900, 800), intArrayOf(10, 20), intArrayOf(3, 7), nobody, IntArray(Bankroll.count) { 10 }, 12)
        assertNull(read(bank.draw()))
        assertNull(read(Frame(720, 1640, IntArray(720 * 1640) { 0xffffff })))
        assertNull(read(Frame(720, 1640, IntArray(720 * 1640))))
    }
}
