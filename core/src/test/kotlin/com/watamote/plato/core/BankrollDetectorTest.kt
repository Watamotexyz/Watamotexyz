package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BankrollDetectorTest {
    private val nobody = IntArray(Bankroll.count) { -1 }
    private val forSale = Bankroll.squares.indices.filter { Bankroll.squares[it].isForSale }

    /** Like the app: finds the board in a small picture, then reads the whole screen. */
    private fun read(sharp: Frame): BankrollSight? {
        val f = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
        val grid = BankrollDetector.findGrid(f) ?: return null
        val scale = sharp.width / f.width.toFloat()
        return BankrollDetector.read(sharp, grid.scaled(scale), BankrollDetector.findButtons(f, grid).scaled(scale))
    }

    @Test
    fun readsEverything() {
        for (seed in 0 until 40) {
            val random = Random(seed)
            val owner = IntArray(Bankroll.count) { if (it in forSale) listOf(-1, -1, 0, 1).random(random) else -1 }
            val rents = IntArray(Bankroll.count) { listOf(10, 15, 25, 30, 47, 60, 80, 90, 135, 250, 380).random(random) }
            val cash = IntArray(2) { random.nextInt(-300, 1500) }
            val worth = IntArray(2) { random.nextInt(5, 2990) }
            val at = IntArray(2) { random.nextInt(Bankroll.count) }
            val turns = random.nextInt(1, 31)
            // Other phones: wider ones, longer ones.
            val (width, height, top) = listOf(Triple(720, 1640, 426f), Triple(1080, 2400, 412f), Triple(1080, 2160, 330f)).random(random)
            val picture = BankrollPicture(cash, worth, at, owner, rents, turns, width = width, height = height, top = top)
            val s = read(picture.draw())
            assertNotNull("board $seed", s)
            val about = "board $seed, $width x $height, at ${at.toList()}"
            assertEquals(about, cash.toList(), s!!.cash.toList())
            assertEquals(about, worth.toList(), s.worth.toList())
            assertEquals(about, at.toList(), s.at.toList())
            assertEquals(about, turns to 3000, s.turnsLeft to s.goal)
            assertNotNull(about, s.roll)
            assertNull(about, s.offer)
            for (i in forSale) {
                if (s.owner[i] != BankrollSight.HIDDEN) assertEquals("$about: ${Bankroll.squares[i].name}", owner[i], s.owner[i])
                else assertTrue("$about: ${Bankroll.squares[i].name}", i in at)
                if (i !in at) assertEquals("$about: ${Bankroll.squares[i].name}", if (owner[i] >= 0) rents[i] else 0, s.shown[i])
            }
        }
    }

    @Test
    fun readsTheCardOfACity() {
        val facts = BankrollFacts()
        for (i in forSale.filter { Bankroll.squares[it].group >= 0 }) {
            val picture = { owner: IntArray ->
                BankrollPicture(intArrayOf(500, 700), intArrayOf(1000, 1050), intArrayOf(i, 3), owner, IntArray(Bankroll.count) { 20 }, 24, canRoll = false, card = i to facts[i]).draw()
            }
            val s = read(picture(nobody))!!
            assertEquals(i, s.offer?.square)
            assertEquals(facts[i], s.offer?.card)
            assertNull(s.roll)
            assertEquals(listOf(500, 700), s.cash.toList())
            assertEquals(24, s.turnsLeft)
            // To build there, not to buy.
            assertNull(read(picture(nobody.copyOf().also { it[i] = 0 }))!!.offer)
        }
    }

    @Test
    fun knowsWhoseTurnItIs() {
        for (myTurn in listOf(true, false)) {
            val f = BankrollPicture(intArrayOf(500, 700), intArrayOf(1000, 1050), intArrayOf(4, 3), nobody, IntArray(Bankroll.count), 24, canRoll = myTurn, myTurn = myTurn).draw()
                .let { Frame.downscale(it.pixels, it.width, it.height) }
            val buttons = BankrollDetector.findButtons(f, BankrollDetector.findGrid(f)!!)
            assertEquals(myTurn, buttons.isMyTurn)
            assertEquals(myTurn, buttons.roll != null)
            assertNull(SceneDetector.detectTurn(f))
        }
    }

    @Test
    fun noticesWhatChanged() {
        fun sight(cash: Int, owner: IntArray) =
            read(BankrollPicture(intArrayOf(cash, 700), intArrayOf(1000, 1050), intArrayOf(4, 3), owner, IntArray(Bankroll.count) { 20 }, 24).draw())!!
        val before = sight(500, nobody)
        assertTrue(before.isLike(sight(500, nobody)))
        assertFalse(before.isLike(sight(450, nobody)))
        assertFalse(before.isLike(sight(500, nobody.copyOf().also { it[10] = 1 })))
    }
}
