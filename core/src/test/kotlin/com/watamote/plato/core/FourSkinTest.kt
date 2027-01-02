package com.watamote.plato.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Boards, pieces and backgrounds nobody has seen: each game is drawn with made-up skins, laid out
 * like the real screen (720 x 1640), then read back.
 */
class FourSkinTest {
    /** A picture: color at a point, both coordinates from -1 to 1. */
    private fun interface Picture {
        fun at(x: Float, y: Float): Int
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        return argb(
            (a.red + (b.red - a.red) * k).toInt(),
            (a.green + (b.green - a.green) * k).toInt(),
            (a.blue + (b.blue - a.blue) * k).toInt()
        )
    }

    private fun Random.color() = argb(nextInt(256), nextInt(256), nextInt(256))

    /** Smooth random clouds. */
    private fun Random.clouds(scale: Float): (Float, Float) -> Float {
        val values = FloatArray(64 * 64) { nextFloat() }
        return { x, y ->
            val u = (x + 7f) * scale
            val v = (y + 7f) * scale
            val x0 = floor(u).toInt()
            val y0 = floor(v).toInt()
            fun g(i: Int, j: Int) = values[(j and 63) * 64 + (i and 63)]
            val fx = u - x0
            val fy = v - y0
            (g(x0, y0) * (1 - fx) + g(x0 + 1, y0) * fx) * (1 - fy) +
                (g(x0, y0 + 1) * (1 - fx) + g(x0 + 1, y0 + 1) * fx) * fy
        }
    }

    private fun Random.piece(): Picture {
        val a = color()
        val b = color()
        val c = color()
        val turn = nextFloat() * 6.28f
        val n = nextInt(2, 7)
        return when (nextInt(6)) {
            0 -> Picture { _, _ -> a }
            1 -> Picture { x, y -> if (hypot(x, y) > 0.8f) b else a }
            // A star, like the usual pieces.
            2 -> Picture { x, y ->
                val r = hypot(x, y)
                val edge = 0.45f + 0.18f * cos((atan2(y, x) + turn) * 5)
                if (r > 0.82f) b else if (r < edge) c else a
            }
            3 -> Picture { x, y -> if (sin((x * cos(turn) + y * sin(turn)) * n * 2) > 0) a else b }
            // A detailed drawing.
            4 -> {
                val shape = clouds(5f)
                val detail = clouds(17f)
                Picture { x, y -> mix(if (shape(x, y) > 0.5f) a else b, c, if (detail(x, y) > 0.62f) 1f else 0f) }
            }
            else -> {
                val shape = clouds(3f)
                Picture { x, y -> mix(a, b, shape(x, y) * 1.4f - 0.2f) }
            }
        }
    }

    private class Position(val board: FourBoard, val last: Long)

    private class Screen(val frame: Frame, val turn: Turn)

    private fun look(p: Picture): List<Int> =
        (0 until 25).map { p.at((it % 5 - 2) * 0.28f, (it / 5 - 2) * 0.28f) }

    /** Would a player tell them apart at a glance? */
    private fun differ(a: List<Int>, b: List<Int>, least: Int) =
        a.indices.sumOf { abs(a[it].red - b[it].red) + abs(a[it].green - b[it].green) + abs(a[it].blue - b[it].blue) } / 75 >= least

    private fun draw(random: Random, position: Position, top: Int, mineOnTheRight: Boolean): Screen {
        val w = 720
        val h = 1640
        val sky = random.color()
        val land = random.color()
        val far = random.clouds(1.5f)
        val near = random.clouds(9f)
        val background = IntArray(w * h) {
            val x = it % w / 360f - 1f
            val y = it / w / 360f
            mix(mix(sky, land, far(x, y) * 1.6f - 0.3f), land, near(x, y) * 0.35f)
        }
        val pixels = background.copyOf()

        // The panel: one tile per cell, with a hole the background shows through.
        val stone = random.color()
        val ring = random.color()
        val grain = random.clouds(11f)
        val hole = random.nextInt(35, 43)
        fun center(c: Int, r: Int) = Pt(15 + 690 * (0.0725f + 0.1425f * c), top + 592 * (0.0853f + 0.1659f * (5 - r)))
        for (y in top until top + 592) for (x in 15 until 705) {
            val c = ((x - 15) / 98.3f).toInt().coerceAtMost(6)
            val r = 5 - ((y - top) / 98.2f).toInt().coerceAtMost(5)
            val p = center(c, r)
            val dx = x + 0.5f - p.x
            val dy = y + 0.5f - p.y
            val d = hypot(dx, dy)
            if (d > hole) pixels[y * w + x] = if (d < hole + 6) ring else mix(stone, 0, grain(dx / 50, dy / 50) * 0.5f)
        }

        fun paint(picture: Picture, p: Pt, radius: Float, from: Float, to: Float) {
            for (y in (p.y - to).toInt()..(p.y + to).toInt()) for (x in (p.x - to).toInt()..(p.x + to).toInt()) {
                val dx = x + 0.5f - p.x
                val dy = y + 0.5f - p.y
                if (hypot(dx, dy) in from..to) pixels[y * w + x] = picture.at(dx / radius, dy / radius)
            }
        }

        // Pieces as different from what surrounds them as a game needs.
        var mine: Picture
        var theirs: Picture
        val around = (0 until 42).map { i -> center(i % 7, i / 7).let { background[it.y.toInt() * w + it.x.toInt()] } }
        do {
            mine = random.piece()
            theirs = random.piece()
            val a = look(mine)
            val b = look(theirs)
        } while (!differ(a, b, 35) || around.any { o -> List(25) { o }.let { !differ(a, it, 35) || !differ(b, it, 35) } })

        val board = position.board
        for (i in 0 until 42) {
            val bit = FourSolver.bit(i % 7, i / 7)
            if ((board.mine or board.theirs) and bit == 0L) continue
            val p = center(i % 7, i / 7)
            paint(if (board.mine and bit != 0L) mine else theirs, p, 40f, 0f, hole.toFloat())
            if (bit == position.last) paint({ _, _ -> -1 }, p, 40f, 39f, 49f)
        }
        val right = if (mineOnTheRight) mine else theirs
        val left = if (mineOnTheRight) theirs else mine
        paint(right, Pt(527f, 131.4f), 17.7f, 0f, 17.7f)
        paint(left, Pt(193f, 131.4f), 17.7f, 0f, 17.7f)
        return Screen(Frame.downscale(pixels, w, h), Turn(null, if (mineOnTheRight) 223f else 137f, 92.5f))
    }

    /** A legal position where it is my turn, without a winner. */
    private fun position(random: Random): Position {
        while (true) {
            val moves = random.nextInt(0, 30)
            val pieces = longArrayOf(0L, 0L)
            val heights = IntArray(7)
            var last = 0L
            for (i in 0 until moves) {
                val c = (0..6).filter { heights[it] < 6 }.random(random)
                last = FourSolver.bit(c, heights[c]++)
                pieces[i % 2] = pieces[i % 2] or last
            }
            if (pieces.none { FourSolver.hasFour(it) }) {
                return Position(FourBoard(pieces[moves % 2], pieces[1 - moves % 2]), last)
            }
        }
    }

    @Test
    fun readsSkinsNeverSeenBefore() {
        val found = IntStream.rangeClosed(1, GAMES).parallel().mapToObj { seed ->
            val random = Random(seed)
            val position = position(random)
            val s = draw(random, position, random.nextInt(400, 700), random.nextInt(4) > 0)
            when (FourDetector.findGrid(s.frame)?.let { FourDetector.read(s.frame, it, s.turn) }) {
                position.board -> "read"
                null -> "unreadable"
                else -> "wrong, seed $seed"
            }
        }.toList().groupingBy { it }.eachCount()
        println(found)
        // No advice is a pity, a wrong one loses the game.
        assertTrue(found.keys.none { it.startsWith("wrong") })
        assertTrue(found.getOrDefault("unreadable", 0) <= GAMES * 0.03)
    }

    private companion object {
        const val GAMES = 300
    }
}
