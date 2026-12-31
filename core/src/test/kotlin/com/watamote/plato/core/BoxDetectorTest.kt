package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class BoxDetectorTest {
    /** What a board can look like. The usual one has the colors of a real screenshot. */
    private class Skin(
        val background: (x: Int, y: Int) -> Int = { _, _ -> WHITE },
        val dot: Int = argb(94, 94, 82),
        val mine: Int = argb(245, 105, 118), val theirs: Int = argb(102, 207, 255),
        /** Color of each player in the header. */
        val header: Pair<Int, Int> = mine to theirs
    )

    /** @param owners 1 for a line or a box of mine, 2 for the other player, by index; 0 when it is not there */
    private class Picture(val grid: BoxGrid, val lines: IntArray, val boxes: IntArray, val skin: Skin) {
        fun draw(): Frame {
            val w = 360
            val h = 820
            val pixels = IntArray(w * h) { skin.background(it % w, it / w) }
            fun paint(x0: Float, y0: Float, x1: Float, y1: Float, color: Int) {
                for (y in y0.toInt() until y1.toInt()) for (x in x0.toInt() until x1.toInt()) {
                    if (x in 0 until w && y in 0 until h) pixels[y * w + x] = color
                }
            }
            fun disk(c: Pt, radius: Float, color: Int) {
                for (y in (c.y - radius - 1).toInt()..(c.y + radius + 1).toInt()) for (x in (c.x - radius - 1).toInt()..(c.x + radius + 1).toInt()) {
                    if (x in 0 until w && y in 0 until h && hypot(x + 0.5f - c.x, y + 0.5f - c.y) <= radius) pixels[y * w + x] = color
                }
            }
            fun color(owner: Int) = if (owner == 1) skin.mine else skin.theirs
            val half = grid.pitch * 0.125f
            for (b in boxes.indices) if (boxes[b] != 0) {
                val p = grid.dot(b % grid.columns, b / grid.columns)
                paint(p.x, p.y, p.x + grid.pitch, p.y + grid.pitch, darker(color(boxes[b])))
            }
            for (l in lines.indices) if (lines[l] != 0) {
                val (a, b) = grid.ends(l)
                if (grid.layout.isHorizontal(l)) paint(a.x, a.y - half, b.x, a.y + half, color(lines[l]))
                else paint(a.x - half, a.y, a.x + half, b.y, color(lines[l]))
            }
            for (r in 0..grid.rows) for (c in 0..grid.columns) disk(grid.dot(c, r), grid.pitch * 0.2f, skin.dot)
            // The header: scores, and whose turn it is.
            paint(210f, 116f, 293f, 146f, argb(16, 128, 232))
            disk(Pt(270f, 98.5f), 14f, skin.header.first)
            disk(Pt(90f, 98.5f), 14f, skin.header.second)
            return Frame(w, h, pixels)
        }
    }

    private fun position(grid: BoxGrid, random: Random, share: Float): Triple<IntArray, IntArray, BoxBoard> {
        val layout = grid.layout
        val lines = IntArray(layout.lines) { if (random.nextFloat() < share) 1 + random.nextInt(2) else 0 }
        val boxes = IntArray(layout.boxes) { b -> if (layout.around[b].all { lines[it] != 0 }) 1 + random.nextInt(2) else 0 }
        val drawn = lines.indices.filter { lines[it] != 0 }.toSet()
        return Triple(lines, boxes, BoxBoard(drawn, boxes.count { it == 1 } - boxes.count { it == 2 }))
    }

    private fun grid(dots: Int, rows: Int): BoxGrid {
        val pitch = 360f / dots
        return BoxGrid(dots - 1, rows - 1, pitch / 2, 410f - (rows - 1) * pitch / 2, pitch)
    }

    @Test
    fun readsTheUsualBoard() {
        val random = Random(3)
        for ((dots, rows) in listOf(6 to 6, 4 to 4, 5 to 5, 7 to 7, 8 to 8, 9 to 9, 5 to 7, 3 to 3)) for (share in listOf(0f, 0.2f, 0.5f, 0.8f, 0.97f)) {
            val grid = grid(dots, rows)
            val (lines, boxes, expected) = position(grid, random, share)
            val frame = Picture(grid, lines, boxes, Skin()).draw()
            val found = BoxDetector.findGrid(frame)
            assertNotNull("$dots x $rows dots, $share", found)
            assertEquals(grid.columns to grid.rows, found!!.columns to found.rows)
            assertEquals(grid.top, found.top, 1.5f)
            val turn = SceneDetector.detectTurn(frame)
            assertNotNull(turn)
            assertEquals(expected, BoxDetector.read(frame, found, turn!!))
        }
    }

    @Test
    fun neverMisreadsASkin() {
        val random = Random(7)
        val unread = IntArray(4)
        val tried = IntArray(4)
        val total = Integer.getInteger("plato.skins", 300)
        repeat(total) {
            fun color() = argb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
            fun far(a: Int, b: Int) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) > 130
            val base = color()
            val other = color()
            val style = random.nextInt(4).also { tried[it]++ }
            val planks = 0.1f + 0.4f * random.nextFloat()
            val background = { x: Int, y: Int ->
                fun mix(t: Float) = argb(
                    (base.red + (other.red - base.red) * t).toInt(), (base.green + (other.green - base.green) * t).toInt(),
                    (base.blue + (other.blue - base.blue) * t).toInt()
                )
                when (style) {
                    0 -> base
                    1 -> mix(y / 820f)
                    2 -> mix(0.1f + 0.1f * sin(x * planks + y * 0.05f)) // wood
                    else -> mix(((x * 7919 + y * 104729) % 97) / 900f) // grain
                }
            }
            // Whatever stands on it has to be visible everywhere, or nobody could play.
            val seen = listOf(base, other) + (0..820 step 40).map { background(180, it) }
            var dot = color()
            while (!seen.all { far(dot, it) }) dot = color()
            // The colors of the players have to stand out for people as well.
            fun player(from: List<Int>): Int {
                while (true) {
                    val c = color()
                    if (saturation(c) > 0.5f && brightness(c) > 0.5f && from.all { far(c, it) }) return c
                }
            }
            val mine = player(seen + dot)
            var theirs = player(seen + dot + mine)
            while (abs(hue(mine) - hue(theirs)).let { minOf(it, 360 - it) } < 30) theirs = player(seen + dot + mine)

            val grid = grid(4 + random.nextInt(5), 4 + random.nextInt(3))
            val (lines, boxes, expected) = position(grid, random, random.nextFloat())
            // Some skins may not use the colors of the header for the lines.
            val header = if (random.nextInt(4) > 0) mine to theirs else argb(245, 105, 118) to argb(102, 207, 255)
            val frame = Picture(grid, lines, boxes, Skin(background, dot, mine, theirs, header)).draw()
            val found = BoxDetector.findGrid(frame)
            var board = found?.let { g -> BoxDetector.read(frame, g, Turn(null, 252f, 131f)) }
            // Then the owners of the boxes cannot be told, only their number.
            if (header.first != mine) board = board?.copy(lead = expected.lead)
            if (board == null) unread[style]++
            else assertEquals("case $it, style $style", expected, board)
        }
        // Wide stripes look like lines: better no advice than a wrong one.
        for (style in 0..3) assertTrue("style $style: ${unread[style]} unreadable of ${tried[style]}", unread[style] <= tried[style] * if (style == 2) 0.35f else 0.06f)
    }

    @Test
    fun aLineBeingDrawnIsNotReadYet() {
        val grid = grid(6, 6)
        val lines = IntArray(grid.layout.lines)
        lines[7] = 1
        val frame = Picture(grid, lines, IntArray(grid.layout.boxes), Skin()).draw()
        // Half of the length is still missing.
        val (a, b) = grid.ends(7)
        val pixels = frame.pixels.copyOf()
        for (y in (a.y - 9).toInt()..(a.y + 9).toInt()) for (x in ((a.x + b.x) / 2).toInt()..(b.x - 13).toInt()) pixels[y * 360 + x] = WHITE
        assertEquals(setOf(7), BoxDetector.read(frame, grid, Turn(null, 252f, 131f))!!.drawn)
        val partial = BoxDetector.read(Frame(360, 820, pixels), grid, Turn(null, 252f, 131f))
        assertTrue("$partial", partial == null || partial.drawn == setOf(7) || partial.drawn.isEmpty())
    }

    @Test
    fun aBoxBeingFilledIsNotReadYet() {
        val grid = grid(6, 6)
        val lines = IntArray(grid.layout.lines)
        for (box in listOf(6, 18)) for (line in grid.layout.around[box]) lines[line] = 1
        val boxes = IntArray(grid.layout.boxes)
        val turn = Turn(null, 252f, 131f)
        boxes[6] = 1
        assertNull(BoxDetector.read(Picture(grid, lines, boxes, Skin()).draw(), grid, turn))
        boxes[18] = 2
        assertEquals(0, BoxDetector.read(Picture(grid, lines, boxes, Skin()).draw(), grid, turn)!!.lead)
    }

    @Test
    fun otherScreensAreNotBoards() {
        val random = Random(1)
        assertNull(BoxDetector.findGrid(Frame(360, 820, IntArray(360 * 820) { WHITE })))
        assertNull(BoxDetector.findGrid(Frame(360, 820, IntArray(360 * 820) { argb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) })))
    }

    private companion object {
        val WHITE = argb(255, 255, 255)

        fun darker(c: Int) = argb(c.red * 3 / 4, c.green * 3 / 4, c.blue * 3 / 4)
    }
}
