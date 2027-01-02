package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class BoxDetectorTest {
    private enum class Paint { PLAIN, STRIPES, OUTLINE, FADING, DASHED }
    private enum class Fill { DARKER, SAME, LIGHT, PICTURE, NONE }
    private enum class Dot { DISK, SQUARE, DIAMOND, RING }

    /** What a player's lines and boxes look like. */
    private class Pen(val color: Int, val paint: Paint = Paint.PLAIN, val fill: Fill = Fill.DARKER, val half: Float = 0.125f)

    /** What a board can look like. The usual one has the colors of a real screenshot. */
    private class Skin(
        val background: (x: Int, y: Int) -> Int = { _, _ -> WHITE },
        val dotColor: Int = argb(94, 94, 82), val dot: Dot = Dot.DISK, val dotSize: Float = 0.2f,
        val mine: Pen = Pen(argb(245, 105, 118)), val theirs: Pen = Pen(argb(102, 207, 255)),
        /** Color of each player in the header. */
        val header: Pair<Int, Int> = mine.color to theirs.color
    )

    /** @param owners 1 for a line or a box of mine, 2 for the other player, by index; 0 when it is not there */
    private class Picture(val grid: BoxGrid, val lines: IntArray, val boxes: IntArray, val skin: Skin) {
        /** Part of each line that is there already. */
        val length = FloatArray(lines.size) { 1f }
        private val w = 360
        private val h = 820
        private val pixels = IntArray(w * h) { skin.background(it % w, it / w) }

        private fun paint(x0: Float, y0: Float, x1: Float, y1: Float, color: (x: Int, y: Int) -> Int?) {
            for (y in y0.toInt() until y1.toInt()) for (x in x0.toInt() until x1.toInt()) {
                if (x in 0 until w && y in 0 until h) color(x, y)?.let { pixels[y * w + x] = it }
            }
        }

        private fun mix(a: Int, b: Int, t: Float) = argb(
            (a.red + (b.red - a.red) * t).toInt(), (a.green + (b.green - a.green) * t).toInt(), (a.blue + (b.blue - a.blue) * t).toInt()
        )

        fun draw(): Frame {
            fun pen(owner: Int) = if (owner == 1) skin.mine else skin.theirs
            for (b in boxes.indices) if (boxes[b] != 0) {
                val p = grid.dot(b % grid.columns, b / grid.columns)
                val pen = pen(boxes[b])
                paint(p.x, p.y, p.x + grid.pitch, p.y + grid.pitch) { x, y ->
                    val away = hypot(x - p.x - grid.pitch / 2, y - p.y - grid.pitch / 2) / grid.pitch
                    when (pen.fill) {
                        Fill.DARKER -> darker(pen.color)
                        Fill.SAME -> pen.color
                        Fill.LIGHT -> mix(skin.background(x, y), pen.color, 0.45f)
                        Fill.PICTURE -> if (away < 0.2f) WHITE else if (away < 0.27f) argb(20, 20, 20) else mix(skin.background(x, y), pen.color, 0.7f)
                        Fill.NONE -> null
                    }
                }
            }
            for (l in lines.indices) if (lines[l] != 0) {
                val (a, b) = grid.ends(l)
                val pen = pen(lines[l])
                val half = grid.pitch * pen.half
                val flat = grid.layout.isHorizontal(l)
                val end = grid.pitch * length[l]
                fun color(along: Float, across: Float): Int? = when (pen.paint) {
                    Paint.PLAIN -> pen.color
                    Paint.STRIPES -> if (((along + across) / grid.pitch * 10).toInt() % 2 == 0) pen.color else mix(pen.color, WHITE, 0.6f)
                    Paint.OUTLINE -> if (abs(across) > half * 0.55f) argb(25, 25, 30) else pen.color
                    Paint.FADING -> mix(pen.color, darker(pen.color), along / grid.pitch)
                    Paint.DASHED -> if ((along / grid.pitch * 14).toInt() % 4 != 3) pen.color else null
                }
                if (flat) paint(a.x, a.y - half, a.x + end, a.y + half) { x, y -> color(x - a.x, y + 0.5f - a.y) }
                else paint(a.x - half, a.y, a.x + half, a.y + end) { x, y -> color(y - a.y, x + 0.5f - a.x) }
            }
            val size = grid.pitch * skin.dotSize
            for (r in 0..grid.rows) for (c in 0..grid.columns) {
                val p = grid.dot(c, r)
                paint(p.x - size - 1, p.y - size - 1, p.x + size + 2, p.y + size + 2) { x, y ->
                    val dx = abs(x + 0.5f - p.x)
                    val dy = abs(y + 0.5f - p.y)
                    skin.dotColor.takeIf {
                        when (skin.dot) {
                            Dot.DISK -> hypot(dx, dy) <= size
                            Dot.SQUARE -> maxOf(dx, dy) <= size
                            Dot.DIAMOND -> dx + dy <= size * 1.2f
                            Dot.RING -> hypot(dx, dy) <= size
                        }
                    }?.let { if (skin.dot == Dot.RING && hypot(dx, dy) < size * 0.55f) mix(it, WHITE, 0.7f) else it }
                }
            }
            // The header: scores, and whose turn it is.
            paint(210f, 116f, 293f, 146f) { x, y -> argb(16, 128, 232).takeIf { hypot(x + 0.5f - (x + 0.5f).coerceIn(225f, 278f), y + 0.5f - 131f) <= 15f } }
            for ((x, color) in listOf(270f to skin.header.first, 90f to skin.header.second)) {
                paint(x - 14, 84.5f, x + 14, 112.5f) { px, py -> color.takeIf { hypot(px + 0.5f - x, py + 0.5f - 98.5f) <= 14f } }
            }
            return Frame(w, h, pixels)
        }
    }

    private class Position(val lines: IntArray, val boxes: IntArray, val board: BoxBoard)

    private fun position(grid: BoxGrid, random: Random, share: Float): Position {
        val layout = grid.layout
        val lines = IntArray(layout.lines) { if (random.nextFloat() < share) 1 + random.nextInt(2) else 0 }
        // It would not be my turn if there were nothing left to draw.
        lines[random.nextInt(layout.lines)] = 0
        val boxes = IntArray(layout.boxes) { b -> if (layout.around[b].all { lines[it] != 0 }) 1 + random.nextInt(2) else 0 }
        val drawn = lines.indices.filter { lines[it] != 0 }.toSet()
        return Position(lines, boxes, BoxBoard(drawn, boxes.count { it == 1 } - boxes.count { it == 2 }))
    }

    private fun grid(dots: Int, rows: Int): BoxGrid {
        val pitch = 360f / dots
        return BoxGrid(dots - 1, rows - 1, pitch / 2, 410f - (rows - 1) * pitch / 2, pitch)
    }

    @Test
    fun readsTheUsualBoard() {
        val random = Random(3)
        for ((dots, rows) in listOf(6 to 6, 4 to 4, 5 to 5, 7 to 7, 8 to 8, 9 to 9, 10 to 10, 5 to 7, 3 to 3)) {
            for (share in listOf(0f, 0.2f, 0.5f, 0.8f, 0.97f, 1f)) {
                val grid = grid(dots, rows)
                val position = position(grid, random, share)
                val frame = Picture(grid, position.lines, position.boxes, Skin()).draw()
                val found = BoxDetector.findGrid(frame)
                assertNotNull("$dots x $rows dots, $share", found)
                assertEquals(grid.columns to grid.rows, found!!.columns to found.rows)
                assertEquals(grid.top, found.top, 1.5f)
                val turn = SceneDetector.detectTurn(frame)
                assertNotNull(turn)
                val reading = BoxDetector.read(frame, found, turn!!)
                assertEquals("$dots x $rows dots, $share", position.board, reading.board)
                assertTrue("$dots x $rows dots, $share", reading.isSure)
                assertTrue(BoxDetector.findGrid(frame, found) === found)
            }
        }
    }

    /** See [SharedScreen]. */
    @Test
    fun readsASharedScreen() {
        val random = Random(4)
        for ((i, dots) in listOf(6, 4, 5, 7, 8).withIndex()) for (share in listOf(0f, 0.3f, 0.7f, 0.95f)) {
            val grid = grid(dots, dots)
            val position = position(grid, random, share)
            val frame = SharedScreen.ofFrame(Picture(grid, position.lines, position.boxes, Skin()).draw(), 20 * i)
            val found = BoxDetector.findGrid(frame)
            assertEquals("$dots dots, $share", grid.columns to grid.rows, found?.columns to found?.rows)
            val reading = BoxDetector.read(frame, found!!, SceneDetector.detectTurn(frame)!!)
            assertEquals("$dots dots, $share", position.board, reading.board)
            assertTrue("$dots dots, $share", reading.isSure)
        }
    }

    private val random = Random(7)
    private fun color() = argb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
    private fun far(a: Int, b: Int, by: Int = 150) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) > by

    private fun background(style: Int): (Int, Int) -> Int {
        val base = if (random.nextInt(4) == 0) argb(18, 18, 20) else color()
        val other = color()
        val planks = 0.1f + 0.4f * random.nextFloat()
        fun mix(t: Float) = argb(
            (base.red + (other.red - base.red) * t).toInt(), (base.green + (other.green - base.green) * t).toInt(),
            (base.blue + (other.blue - base.blue) * t).toInt()
        )
        return when (style) {
            0 -> { _, _ -> base }
            1 -> { _, y -> mix(y / 820f) }
            2 -> { x, y -> mix(0.1f + 0.1f * sin(x * planks + y * 0.05f)) } // wood
            else -> { x, y -> mix(((x * 7919 + y * 104729) % 97) / 900f) } // grain
        }
    }

    private fun skin(style: Int): Skin {
        val background = background(style)
        // Whatever stands on it has to be visible everywhere, or nobody could play.
        val seen = (0..820 step 40).flatMap { y -> listOf(20, 100, 180, 300).map { background(it, y) } }
        fun pick(from: List<Int>, lively: Boolean): Int {
            while (true) {
                val c = color()
                if (lively && (saturation(c) < 0.5f || brightness(c) < 0.5f)) continue
                if (from.all { far(c, it) }) return c
            }
        }
        val dot = pick(seen, false)
        val mine = pick(seen + dot, true)
        var theirs = pick(seen + dot + mine, true)
        while (abs(hue(mine) - hue(theirs)).let { minOf(it, 360 - it) } < 30) theirs = pick(seen + dot + mine, true)
        fun pen(color: Int) = Pen(color, Paint.entries.random(random), Fill.entries.random(random), 0.08f + 0.07f * random.nextFloat())
        // Some skins may not use the colors of the header for the lines.
        val header = if (random.nextInt(4) > 0) mine to theirs else argb(245, 105, 118) to argb(102, 207, 255)
        return Skin(background, dot, Dot.entries.random(random), 0.16f + 0.08f * random.nextFloat(), pen(mine), pen(theirs), header)
    }

    @Test
    fun readsAnySkin() {
        val total = Integer.getInteger("plato.skins", 400)
        val names = listOf("plain", "gradient", "wood", "grain")
        val tried = IntArray(4)
        val lost = IntArray(4)
        val unsure = IntArray(4)
        val wrong = IntArray(4)
        val surelyWrong = IntArray(4)
        repeat(total) {
            val style = it % 4
            tried[style]++
            val grid = grid(4 + random.nextInt(5), 4 + random.nextInt(3))
            val position = position(grid, random, random.nextFloat())
            val skin = skin(style)
            val frame = Picture(grid, position.lines, position.boxes, skin).draw()
            val found = BoxDetector.findGrid(frame)
            if (found == null || found.columns != grid.columns || found.rows != grid.rows) {
                lost[style]++
                if (System.getProperty("plato.show") != null) println("$it ${names[style]} lost ${skin.dot} ${skin.dotSize} dots=${grid.columns + 1}x${grid.rows + 1} found=${found?.columns}x${found?.rows} drawn ${position.board.drawn.size}/${grid.layout.lines}")
                return@repeat
            }
            val reading = BoxDetector.read(frame, found, Turn(null, 252f, 133.5f))
            if (!reading.isSure) unsure[style]++
            if (reading.board.drawn != position.board.drawn) {
                wrong[style]++
                if (reading.isSure) surelyWrong[style]++
                if (System.getProperty("plato.show") != null) {
                    println("$it ${names[style]} sure=${reading.isSure} dots=${grid.columns + 1} missed=${position.board.drawn - reading.board.drawn} " +
                        "invented=${reading.board.drawn - position.board.drawn} of ${position.board.drawn.size}: ${skin.mine.paint}/${skin.mine.fill} ${skin.theirs.paint}/${skin.theirs.fill} ${skin.dot}")
                }
            }
        }
        for (s in 0..3) println("${names[s]}: ${tried[s]} boards, not found ${lost[s]}, unsure ${unsure[s]}, wrong ${wrong[s]}, surely wrong ${surelyWrong[s]}")
        for (s in 0..3) {
            assertTrue("${names[s]}: ${lost[s]} not found of ${tried[s]}", lost[s] <= tried[s] * 0.05f)
            assertTrue("${names[s]}: ${wrong[s]} misread of ${tried[s]}", wrong[s] <= tried[s] * 0.05f)
            assertTrue("${names[s]}: ${surelyWrong[s]} misread for sure of ${tried[s]}", surelyWrong[s] <= tried[s] * 0.02f)
        }
    }

    @Test
    fun oneOddPlayerDoesNotHideTheOther() {
        // The usual colors for me, a skin of its own for the other one, whose header does not tell.
        val grid = grid(6, 6)
        val white = argb(255, 255, 255)
        for (paint in Paint.entries) for (fill in Fill.entries) {
            val pen = Pen(argb(120, 70, 200), paint, fill)
            val skin = Skin(theirs = pen, header = argb(245, 105, 118) to argb(102, 207, 255), background = { _, _ -> white })
            for (share in listOf(0.1f, 0.4f, 0.75f, 0.95f)) {
                val position = position(grid, random, share)
                val frame = Picture(grid, position.lines, position.boxes, skin).draw()
                val found = BoxDetector.findGrid(frame)!!
                val reading = BoxDetector.read(frame, found, Turn(null, 252f, 133.5f))
                assertEquals("$paint $fill $share", position.board.drawn, reading.board.drawn)
            }
        }
    }

    /** At the sizes of a few phones, with the colors of a few skins. */
    @Test
    fun readsTheScores() {
        val colors = listOf(argb(245, 105, 118) to argb(102, 207, 255), argb(60, 160, 70) to argb(240, 170, 30), argb(90, 60, 200) to argb(30, 30, 40))
        for (width in listOf(720, 1080, 1220)) for ((mine, theirs) in colors) for ((a, b) in listOf(0 to 0, 1 to 7, 12 to 9, 4 to 21, 18 to 3)) {
            val scale = width / 360f
            val image = BufferedImage(width, (130 * scale).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.scale(scale.toDouble(), scale.toDouble())
            g.color = Color.WHITE
            g.fillRect(0, 0, 360, 130)
            // My avatar is on the right this time.
            for ((x, color, score) in listOf(Triple(270f, mine, a), Triple(90f, theirs, b))) {
                g.color = Color(color)
                g.fill(Ellipse2D.Float(x - 14, 84.5f, 28f, 28f))
                val digits = score.toString()
                digits.forEachIndexed { i, c -> g.glyph(OpenSans.SEMI_BOLD[c - '0'], x + (i - (digits.length - 1) / 2f) * 7.2f, 94.5f, 8.7f, 0xffffff) }
            }
            val f = Frame(width, image.height, image.getRGB(0, 0, width, image.height, null, 0, width))
            val scores = BoxDetector.scores(f, Turn(null, 252f, 132f), scale)
            assertEquals("$width wide", a to b, scores?.let { it.mine to it.theirs })
        }
    }

    @Test
    fun aLineBeingDrawnIsNotSure() {
        val grid = grid(6, 6)
        val lines = IntArray(grid.layout.lines)
        for (l in listOf(3, 12, 40)) lines[l] = 2
        lines[7] = 1
        val turn = Turn(null, 252f, 133.5f)
        for (part in listOf(0.45f, 0.55f, 0.65f)) {
            val picture = Picture(grid, lines, IntArray(grid.layout.boxes), Skin())
            picture.length[7] = part
            assertFalse("$part", BoxDetector.read(picture.draw(), grid, turn).isSure)
        }
        val done = BoxDetector.read(Picture(grid, lines, IntArray(grid.layout.boxes), Skin()).draw(), grid, turn)
        assertTrue(done.isSure)
        assertEquals(setOf(3, 7, 12, 40), done.board.drawn)
    }

    @Test
    fun aBoxBeingFilledIsNotSure() {
        val grid = grid(6, 6)
        val lines = IntArray(grid.layout.lines)
        for (box in listOf(6, 18)) for (line in grid.layout.around[box]) lines[line] = 1
        val boxes = IntArray(grid.layout.boxes)
        val turn = Turn(null, 252f, 133.5f)
        boxes[6] = 1
        assertFalse(BoxDetector.read(Picture(grid, lines, boxes, Skin()).draw(), grid, turn).isSure)
        boxes[18] = 2
        val reading = BoxDetector.read(Picture(grid, lines, boxes, Skin()).draw(), grid, turn)
        assertTrue(reading.isSure)
        assertEquals(0, reading.board.lead)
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
