package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.random.Random

class BayTest {
    private val usual = BayShape(9, 12, true)
    private val from = Pt(4.5f, 12.136f)

    private fun small(f: Frame) = Frame.downscale(f.pixels, f.width, f.height)

    /** Rows of colors as in [Bay.NAMES], with points for empty places. */
    private fun cells(shape: BayShape, vararg rows: String): List<Int> {
        val all = IntArray(shape.cells)
        for ((r, row) in rows.withIndex()) for ((c, x) in row.trim().split(" ").withIndex()) if (x != ".") all[shape.cell(r, c)] = x.toInt()
        return all.toList()
    }

    private fun some(shape: BayShape, rows: Int, share: Double, random: Random): List<Int> {
        val f = BayField(shape, ByteArray(shape.cells))
        for (r in 0 until rows) for (c in 0 until shape.count(r)) {
            val i = shape.cell(r, c)
            if ((r == 0 || shape.around[i].any { it < i && f.cells[it] > 0 }) && random.nextDouble() < share) f.cells[i] = (1 + random.nextInt(8)).toByte()
        }
        return f.cells.map { it.toInt() }
    }

    @Test
    fun readsGames() {
        val random = Random(4)
        for ((width, height) in listOf(720 to 1640, 1080 to 2340, 1440 to 3120)) repeat(25) { round ->
            val isWide = round % 4 != 0
            val shape = BayShape(if (round % 9 == 8) 8 else 9, 11, isWide)
            val cells = some(shape, if (round % 9 == 8) 4 else round % 10, listOf(0.3, 0.7, 1.0)[round % 3], random)
            val picture = BayPicture(shape, cells, 1 + round % 8, 1 + (round + 3) % 8, width, height, random.nextInt(5).toFloat(), (0.5f + random.nextFloat() * 2).takeIf { round % 2 == 0 }, seed = round)
            val f = small(picture.draw())
            val what = "$width, round $round"
            val place = BayDetector.find(f)
            assertNotNull(what, place)
            val s = BayDetector.read(f, place!!)
            assertNotNull(what, s)
            assertEquals(what, 1 + round % 8, s!!.color)
            assertEquals(what, 1 + (round + 3) % 8, s.next)
            assertEquals(what, cells.count { it != Bay.NONE }, s.count)
            assertTrue(what, !s.isMoving)
            if (s.count == 0) return@repeat
            assertEquals(what, shape.columns, s.shape.columns)
            assertEquals(what, shape.firstIsWide, s.shape.firstIsWide)
            for (i in cells.indices) if (cells[i] != Bay.NONE) assertEquals("$what: $i", cells[i], s.cells[i])
        }
    }

    @Test
    fun seesWhatFlies() {
        val random = Random(7)
        repeat(30) { round ->
            val cells = some(usual, 3, 1.0, random)
            val at = Pt(0.6f + random.nextFloat() * 7.8f, 4f + random.nextFloat() * 5)
            val f = small(BayPicture(usual, cells, 3, 6, flying = at to 1 + round % 8).draw())
            val s = BayDetector.read(f, BayDetector.find(f)!!)
            assertTrue("round $round at $at", s == null || s.isMoving)
        }
    }

    @Test
    fun otherGamesAreNotThis() {
        for (game in Rehearsal.GAMES) if (game != "bubbles") {
            val image = Rehearsal.picture(game).use { javax.imageio.ImageIO.read(it) }
            assertNull(game, BayDetector.find(small(Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width)))))
        }
    }

    @Test
    fun dropsWhatHangs() {
        // The three yellow ones hold all the red ones.
        val cells = cells(usual, "6 4 6 3 3 4 6 4 6", ". . . 1 . . . .", ". . . 1 5 . . . .", ". . . 5 1 . . .")
        val best = BaySolver().advise(usual, cells, from, 3, 4).first()
        assertEquals(3, best.popped)
        assertEquals(5, best.dropped)
    }

    @Test
    fun usesTheWalls() {
        // A roof covers the only pair: there is no straight way.
        val cells = cells(usual, "6 4 5 6 4 5 6 1 1", "4 5 6 4 5 6 . .", "6 4 5 6 4 5 . . .", "4 5 6 4 5 . . .", "5 6 4 5 6 . . . .", "6 4 5 6 4 . . .", "4 6 4 6 5 6 . . .")
        val best = BaySolver().advise(usual, cells, from, 1, 4).first()
        assertEquals(3, best.popped)
        assertTrue(best.path.size >= 2)
        // The walls send it back at the same angle.
        for ((a, b) in best.path.dropLast(1).zipWithNext()) assertEquals(abs(kotlin.math.tan(best.angle)), abs((a.y - b.y) / (a.x - b.x)), 0.01f)
    }

    /** What it promises really happens, for both sizes that a bubble may have. */
    @Test
    fun keepsItsPromises() {
        val random = Random(11)
        repeat(60) { round ->
            val cells = some(usual, 2 + round % 6, if (round % 2 == 0) 1.0 else 0.7, random)
            val color = 1 + random.nextInt(8)
            val best = BaySolver().advise(usual, cells, from, color, 1 + random.nextInt(8)).first()
            assertTrue(BaySolver.check(usual, cells, from, color, best))
            assertEquals(from, best.path.first())
            assertTrue(best.angle > 0 && best.angle < PI)
            val field = BayField(usual, ByteArray(usual.cells) { cells[it].toByte() })
            assertEquals(0, cells[best.cell])
            field.put(best.cell, color)
            assertEquals(best.popped, field.popped)
            assertEquals(best.dropped, field.dropped)
            assertTrue(field.isHeld())
        }
    }

    /** Everything can be cleared, with a few bubbles. */
    @Test
    fun clearsAll() {
        val random = Random(3)
        val solver = BaySolver()
        var shape = usual
        var field = BayField(shape, ByteArray(shape.cells))
        for (i in some(usual, 3, 1.0, random).withIndex()) field.cells[i.index] = i.value.coerceAtMost(6).toByte()
        var color = 1
        var next = 2
        var shots = 0
        // No row comes down here: it has to clear nearly everything.
        while (field.cells.any { it > 0 } && shots < 80) {
            val best = solver.advise(shape, field.cells.map { it.toInt() }, from, color, next).first()
            field.put(best.cell, color)
            color = next
            next = field.cells.filter { it > 0 }.randomOrNull(random)?.toInt() ?: 1
            shots++
        }
        assertTrue("$shots shots", shots < 60)
    }
}
