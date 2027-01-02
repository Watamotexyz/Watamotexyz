package com.watamote.plato.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.nio.IntBuffer
import java.util.Random

class ScreenTest {
    private val random = Random(5)

    private fun noise(size: Int) = IntArray(size) { random.nextInt() or (0xff shl 24) }

    /** Red and blue the other way round, with a few more pixels at the end of each row. */
    private fun android(pixels: IntArray, width: Int, more: Int) = IntArray(pixels.size / width * (width + more)).also { out ->
        for (i in pixels.indices) out[i / width * (width + more) + i % width] = argb(pixels[i].blue, pixels[i].green, pixels[i].red)
    }

    /** What [Reduction] has to do, written in the simplest way. */
    private fun reduced(pixels: IntArray, width: Int, height: Int, x: Int, y: Int): Int {
        val scale = width / 360f
        val sum = IntArray(4)
        for (sy in (y * scale).toInt() until ((y + 1) * scale).toInt().coerceAtMost(height)) for (sx in (x * scale).toInt() until ((x + 1) * scale).toInt().coerceAtMost(width)) {
            val c = pixels[sy * width + sx]
            sum[0] += c.red
            sum[1] += c.green
            sum[2] += c.blue
            sum[3]++
        }
        return argb(sum[0] / sum[3], sum[1] / sum[3], sum[2] / sum[3])
    }

    @Test
    fun readsAllSizesOfScreens() {
        for ((width, height) in listOf(720 to 1640, 1080 to 2400, 1440 to 3200, 810 to 1801)) {
            val pixels = noise(width * height)
            val screen = Screen(width, height)
            screen.show(IntBuffer.wrap(android(pixels, width, 16)), width + 16)
            val r = screen.reduction
            for (area in listOf(Area(0, 0, r.width, r.height), Area(31, 57, 124, 200))) {
                val expected = IntArray(area.width * area.height) { reduced(pixels, width, height, area.left + it % area.width, area.top + it / area.width) }
                assertArrayEquals(expected, screen.grab(area)!!.pixels)
                val place = r.onScreen(area)
                val sharp = screen.grabSharp(area)!!
                assertEquals(place.width, sharp.width)
                assertArrayEquals(IntArray(place.width * place.height) { pixels[(place.top + it / place.width) * width + place.left + it % place.width] }, sharp.pixels)
            }
            assertArrayEquals(screen.grab(Area(0, 0, r.width, r.height))!!.pixels, Frame.downscale(pixels, width, height).pixels)
        }
    }

    @Test
    fun givesTheSameFrameUntilSomethingChangesThere() {
        val pixels = noise(720 * 1640)
        val screen = Screen(720, 1640)
        fun show() = screen.show(IntBuffer.wrap(android(pixels, 720, 0)), 720)
        val here = Area(10, 10, 60, 60)
        assertNull(screen.grab(here))
        show()
        val small = screen.grab(here)
        val sharp = screen.grabSharp(here)
        assertSame(small, screen.grab(here))
        // Something else moves.
        for (y in 1000 until 1004) pixels[y * 720 + 300] = 0
        show()
        assertSame(small, screen.grab(here))
        assertSame(sharp, screen.grabSharp(Area(10, 10, 60, 60)))
        val before = small!!.pixels.copyOf()
        for (y in 40 until 44) pixels[y * 720 + 40] = pixels[y * 720 + 40].inv() or (0xff shl 24)
        show()
        assertNotSame(small, screen.grab(here))
        assertNotSame(sharp, screen.grabSharp(here))
        // Whoever kept the earlier one still has what it showed.
        assertArrayEquals(before, small.pixels)
        // Many others in between.
        for (i in 0 until 20) screen.grab(Area(i, 0, i + 5, 5))
        assertEquals(50, screen.grab(here)!!.width)
    }

    /** Only a few rows are compared: that must not show. */
    @Test
    fun seesEverythingThatChanges() {
        for ((width, height) in listOf(720 to 1640, 1080 to 2400)) {
            val pixels = noise(width * height)
            var time = 0L
            val screen = Screen(width, height) { time }
            val r = screen.reduction
            val areas = listOf(Area(0, 0, r.width, r.height), Area(0, 100, 360, 463), Area(33, 57, 124, 200))
            for (image in 0 until 30) {
                // Something moves, and sometimes only a line: that one is seen once everything stays as it is.
                val isThin = image % 3 == 2
                repeat(random.nextInt(4)) {
                    val w = 1 + random.nextInt(200)
                    val h = if (isThin) 1 + random.nextInt(3) else 4 + random.nextInt(100)
                    val x = random.nextInt(width - w)
                    val y = random.nextInt(height - h)
                    for (i in 0 until w * h) pixels[(y + i / w) * width + x + i % w] = random.nextInt() or (0xff shl 24)
                }
                screen.show(IntBuffer.wrap(android(pixels, width, 8)), width + 8)
                val small = areas.map { screen.grab(it) }
                val sharp = screen.grabSharp(areas[1])
                if (isThin) time += 100_000_000
                val fresh = Screen(width, height).also { it.show(IntBuffer.wrap(android(pixels, width, 8)), width + 8) }
                for ((i, area) in areas.withIndex()) {
                    val now = screen.grab(area)!!
                    if (!isThin) assertSame(small[i], now)
                    assertArrayEquals("$image $i", fresh.grab(area)!!.pixels, now.pixels)
                }
                if (!isThin) assertSame(sharp, screen.grabSharp(areas[1]))
                assertArrayEquals(fresh.grabSharp(areas[1])!!.pixels, screen.grabSharp(areas[1])!!.pixels)
                time += 16_000_000
            }
        }
    }

    @Test
    fun remembersTheLastAnswer() {
        val memo = Memo<String?>()
        var works = 0
        fun ask(f: Frame, n: Int) = memo.of(f, n) { works++; if (n == 0) null else "$n" }
        val a = Frame(1, 1, IntArray(1))
        val b = Frame(1, 1, IntArray(1))
        assertEquals("3", ask(a, 3))
        assertEquals("3", ask(a, 3))
        assertEquals(1, works)
        assertNull(ask(a, 0))
        assertNull(ask(a, 0))
        assertEquals(2, works)
        ask(b, 0)
        assertEquals(3, works)
    }
}
