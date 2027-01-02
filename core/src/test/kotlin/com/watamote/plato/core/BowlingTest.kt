package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class BowlingTest {
    private fun small(f: Frame) = Frame.downscale(f.pixels, f.width, f.height)
    private fun pins(vararg numbers: Int) = numbers.associate { it - 1 to Bowling.SPOTS[it - 1] }

    private fun read(f: Frame): Pair<BowlingSight, Map<Int, Pt>>? {
        val s = BowlingDetector.find(small(f)) ?: return null
        val area = BowlingDetector.pinArea(s.lane, Frame.WORK_WIDTH)
        val a = Reduction(f.width, f.height).onScreen(area)
        val sharp = Frame(a.width, a.height, IntArray(a.width * a.height) { f.pixels[(a.top + it / a.width) * f.width + a.left + it % a.width] })
        return s to BowlingDetector.pins(sharp, s.lane.from(area.left, area.top).scaled(f.width / Frame.WORK_WIDTH.toFloat()))
    }

    @Test
    fun readsPins() {
        val random = Random(6)
        for ((width, height) in listOf(720 to 1640, 1080 to 2460, 1440 to 3280)) repeat(20) { round ->
            val standing = if (round == 0) Bowling.SPOTS.indices.toList() else Bowling.SPOTS.indices.filter { random.nextInt(10) < 1 + round % 8 }
            val truth = standing.associateWith { Bowling.SPOTS[it] }
            val color = listOf(0x0a5cf3, 0xe10604, 0x12a53c, 0x8a1ae0)[round % 4]
            val what = "$width, round $round, pins ${Bowling.names(standing)}"
            val (s, seen) = read(BowlingPicture(truth, width, height, color).draw()) ?: throw AssertionError(what)
            assertEquals(what, standing, seen.keys.sorted())
            assertTrue("$what: ${s.from}", abs(s.from.x - Bowling.START.x) < 0.01f && abs(s.from.y - Bowling.START.y) < 0.1f)
            assertTrue(what, abs(hue(s.color) - hue(color)) < 8)
        }
    }

    @Test
    fun followsTheBall() {
        for (x in listOf(-0.4f, -0.1f, 0f, 0.22f, 0.45f)) for (y in listOf(3f, 4.5f, 6f)) for (color in listOf(0x0a5cf3, 0xe10604)) {
            val f = small(BowlingPicture(pins(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), color = color, ball = Pt(x, y)).draw())
            assertNull(BowlingDetector.find(f))
            val at = BowlingDetector.roll(f, color or (255 shl 24))
            assertNotNull("$x, $y", at)
            assertEquals("$x, $y", x, at!!, 0.02f)
            assertNull(BowlingDetector.roll(f, 0x12a53c or (255 shl 24)))
        }
    }

    @Test
    fun otherGamesAreNotBowling() {
        for (game in Rehearsal.GAMES) if (game != "bowling") {
            val image = Rehearsal.picture(game).use { javax.imageio.ImageIO.read(it) }
            assertNull(game, BowlingDetector.find(small(Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width)))))
        }
    }

    @Test
    fun hitsWhatIsLeft() {
        for (i in 1..10) {
            val best = BowlingSolver.advise(pins(i), Bowling.START, true)!!
            assertEquals(i - 1, best.first)
            assertTrue("$i: ${best.all}", best.all > 0.95f)
        }
        // Those that stand behind each other, or next to each other, fall with one ball.
        for (group in listOf(listOf(2, 4, 5), listOf(3, 6, 10), listOf(6, 10), listOf(2, 8), listOf(1, 2, 3))) {
            val best = BowlingSolver.advise(pins(*group.toIntArray()), Bowling.START, true)!!
            assertTrue("$group: ${best.all}", best.all > 0.6f)
        }
        // A strike is next to the first pin, not in the middle of it: on the side where the ball comes from.
        val strike = BowlingSolver.advise(pins(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), Bowling.START, false)!!
        assertEquals(0, strike.first)
        assertTrue("${strike.at}", strike.at in -0.1f..-0.02f)
        assertNull(BowlingSolver.advise(emptyMap(), Bowling.START, true))
    }

    @Test
    fun knowsWhereItWent() {
        val way = BowlingWay()
        assertNull(way.end())
        for (i in 0 until 20) way.add(1000L + 60 * i, -0.12f + 0.01f * i)
        // Then it touches a pin.
        for (i in 20 until 25) way.add(1000L + 60 * i, 0.07f + 0.05f * (i - 19))
        assertEquals(0.07f, way.end()!!, 0.015f)
    }

    @Test
    fun learnsFromThrows() {
        val memory = BowlingMemory()
        assertEquals(0.1f, memory.aim(0.1f), 0.001f)
        // One throw changes a bit, many of them correct everything.
        memory.add(0.1f, 0.16f)
        assertTrue(memory.aim(0.1f) in 0.05f..0.09f)
        val random = Random(1)
        fun roll(aimed: Float) = aimed * 1.3f + 0.05f + 0.01f * (random.nextFloat() - 0.5f)
        for (wanted in listOf(-0.05f, 0.3f, -0.05f, -0.32f, 0.19f, -0.05f, 0.1f, -0.2f, 0.31f, -0.05f, 0f, -0.1f)) memory.aim(wanted).let { memory.add(it, roll(it)) }
        for (wanted in listOf(-0.3f, -0.05f, 0.1f, 0.3f)) assertEquals(wanted, roll(memory.aim(wanted)), 0.045f)
        // The gutter tells nothing.
        val before = memory.aim(0.1f)
        memory.add(-0.1f, 0.5f)
        assertEquals(before, memory.aim(0.1f), 0f)
    }
}
