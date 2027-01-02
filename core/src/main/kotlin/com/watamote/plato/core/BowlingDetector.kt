package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Reads a game of bowling in a [Frame]. */
object BowlingDetector {
    private fun most(c: Int) = maxOf(c.red, c.green, c.blue)
    private fun least(c: Int) = minOf(c.red, c.green, c.blue)
    private fun isDark(c: Int) = most(c) < 75
    private fun isWood(c: Int) = c.red > c.green && c.green > c.blue && c.red > 95 && c.red - c.blue in 25..125 && (c.green - c.blue) * 5 > (c.red - c.blue) * 2

    /** The lane, the ball and where both are, or null when it is not time to throw. */
    fun find(f: Frame): BowlingSight? {
        val foul = foulLine(f) ?: return null
        val lane = lane(f, foul.toFloat(), (foul - f.height / 3).coerceAtLeast(0), foul - 4) ?: return null
        val radius = Bowling.BALL * lane.width(lane.onScreen(Bowling.START).y)
        val ball = ball(f, lane, radius) ?: return null
        return BowlingSight(lane, ball, radius, color(f, ball, radius))
    }

    /** Whether the camera is where the ball waits. */
    fun isWaiting(f: Frame) = foulLine(f) != null

    /** The dark line between the floor where the ball waits and the lane. */
    private fun foulLine(f: Frame): Int? {
        fun light(x: Int, y: Int) = most(f.pixels[y * f.width + x])
        var best = -1
        var least = 0
        for (y in f.height * 3 / 5 until f.height * 6 / 7) {
            var count = 0
            for (x in f.width / 20 until f.width * 19 / 20 step 4) {
                val here = light(x, y)
                if (here < light(x, y - 3) * 0.62f && here < light(x, y + 3) * 0.62f) count++
            }
            if (count > least) {
                least = count
                best = y
            }
        }
        return best.takeIf { least > f.width * 9 / 40 * 0.7f }
    }

    /** Its sides, from the gutters next to them. Both lead to the same point, right above the middle of the screen. */
    private fun lane(f: Frame, foul: Float, top: Int, bottom: Int): BowlingLane? {
        val middle = f.width / 2f
        val rows = ArrayList<Pair<Float, Float>>()
        var wood = 0
        var all = 0
        for (y in top..bottom step 4) for (side in intArrayOf(-1, 1)) {
            var run = 0
            var x = f.width / 2
            while (x in 0 until f.width && run < 5) {
                val c = f.pixels[y * f.width + x]
                if (isDark(c)) run++ else run = 0
                if (isWood(c)) wood++
                all++
                x += side
            }
            if (run == 5) rows.add(y + 0.5f to abs(x - 5 * side + 0.5f - middle))
        }
        if (wood < all * 0.55f) return null
        var best: BowlingLane? = null
        var most = 0
        for (i in rows.indices) for (j in i + 8 until rows.size) {
            val (y0, x0) = rows[i]
            val (y1, x1) = rows[j]
            if (y1 - y0 < f.height / 12f) continue
            val slope = (x1 - x0) / (y1 - y0)
            if (slope !in 0.2f..0.45f) continue
            val horizon = y0 - x0 / slope
            val count = rows.count { (y, x) -> abs(slope * (y - horizon) - x) < 1.6f }
            if (count > most) {
                most = count
                best = BowlingLane(middle, horizon, slope, foul)
            }
        }
        val rough = best?.takeIf { most >= (bottom - top) / 4 * 0.6f && abs(it.horizon) < f.height * 0.1f } ?: return null
        // All the rows that agree make it exact.
        val good = rows.filter { (y, x) -> abs(rough.slope * (y - rough.horizon) - x) < 1.6f }
        val my = good.map { it.first }.average().toFloat()
        val mx = good.map { it.second }.average().toFloat()
        val slope = (good.sumOf { ((it.first - my) * (it.second - mx)).toDouble() } / good.sumOf { ((it.first - my) * (it.first - my)).toDouble() }).toFloat()
        return BowlingLane(middle, my - mx / slope, slope, foul)
    }

    /**
     * Follows the ball on the lane, while the camera goes with it.
     * @param color of the ball, see [BowlingSight]
     * @return how far it is from the middle, in widths of the lane, or null when it can not be seen
     */
    fun roll(f: Frame, color: Int): Float? {
        val lane = lane(f, f.height.toFloat(), f.height / 3, f.height * 11 / 20) ?: return null
        val likes = ColorMemo { c -> if (isLike(c, color)) 1 else 0 }
        var widest = 0
        var at = Pt(0f, 0f)
        for (y in f.height * 3 / 10 until f.height) {
            var run = 0
            for (x in 0..f.width) {
                if (x < f.width && likes[f.pixels[y * f.width + x]] == 1) {
                    run++
                    continue
                }
                if (run > widest) {
                    widest = run
                    at = Pt(x - run / 2f, y + 0.5f)
                }
                run = 0
            }
        }
        val floor = lane.width(at.y + 0.45f * widest)
        if (widest < 8 || abs(widest / floor - 2 * Bowling.BALL) > 0.05f) return null
        return ((at.x - lane.middle) / floor).takeIf { abs(it) < 0.52f }
    }

    private fun isLike(c: Int, color: Int): Boolean {
        val range = most(color) - least(color)
        if (range < 60) return abs(c.red - color.red) + abs(c.green - color.green) + abs(c.blue - color.blue) < 90
        return most(c) - least(c) > range / 3 && most(c) > most(color) / 3 && abs(hue(c) - hue(color)).let { minOf(it, 360 - it) } < 10
    }

    /** The round thing on the floor. */
    private fun ball(f: Frame, lane: BowlingLane, radius: Float): Pt? {
        val usual = lane.onScreen(Bowling.START).let { Pt(it.x, it.y - 0.9f * radius) }
        val top = (usual.y - radius * 1.7f).toInt().coerceAtLeast(lane.foul.toInt() + 2)
        val bottom = (usual.y + radius * 1.7f).toInt().coerceAtMost(f.height - 1)
        if (bottom <= top) return null
        // How many pixels up to each one of its row are something else than wood.
        val width = f.width + 1
        val sums = IntArray(width * (bottom - top + 1))
        for (y in top..bottom) for (x in 0 until f.width) {
            sums[(y - top) * width + x + 1] = sums[(y - top) * width + x] + if (isWood(f.pixels[y * f.width + x])) 0 else 1
        }
        val r = radius.roundToInt()
        val half = IntArray(2 * r + 1) { kotlin.math.sqrt((r * r - (it - r) * (it - r)).toFloat()).toInt() }
        val size = half.sumOf { 2 * it + 1 }
        var best: Pt? = null
        var most = size * 8 / 10
        for (cy in (usual.y - radius * 0.3f).toInt()..(usual.y + radius * 0.3f).toInt()) {
            if (cy - r < top || cy + r > bottom) continue
            for (cx in r until f.width - r) {
                var count = 0
                for (i in half.indices) {
                    val row = (cy - r + i - top) * width
                    count += sums[row + cx + half[i] + 1] - sums[row + cx - half[i]]
                }
                if (count > most) {
                    most = count
                    best = Pt(cx + 0.5f, cy + 0.5f)
                }
            }
        }
        return best
    }

    private fun color(f: Frame, at: Pt, radius: Float): Int {
        val r = (radius / 4).toInt()
        val reds = ArrayList<Int>()
        for (dx in -r..r) reds.add(f.pixels[at.y.toInt() * f.width + (at.x - radius / 2).toInt() + dx])
        return reds.sortedBy { it.red + it.green + it.blue }[reds.size / 2]
    }

    private const val CREAM = 1
    private const val RED = 2

    private fun kind(c: Int) = when {
        c.red > 110 && c.green < 75 && c.blue < 75 -> RED
        c.red > 165 && c.green > 145 && c.blue > 95 && c.red - c.blue < 100 -> CREAM
        else -> 0
    }

    /** Points of a pin and what is there. Lengths are in heights of the pin, from the middle and from its top. */
    private val points: List<Triple<Float, Float, Int>> = ArrayList<Triple<Float, Float, Int>>().apply {
        for (a in 0 until 8) add(Triple(0.062f * cos(a * Math.PI / 4).toFloat(), 0.085f + 0.062f * sin(a * Math.PI / 4).toFloat(), CREAM))
        add(Triple(0f, 0.05f, CREAM))
        for (y in listOf(0.29f, 0.33f, 0.37f)) for (x in listOf(-0.03f, 0f, 0.03f)) add(Triple(x, y, RED))
        for (x in listOf(-0.05f, 0f, 0.05f)) add(Triple(x, 0.435f, RED))
        for (y in listOf(0.52f, 0.6f, 0.68f, 0.76f, 0.84f)) for (x in listOf(-0.1f, -0.05f, 0f, 0.05f, 0.1f)) add(Triple(x, y, CREAM))
        for (x in listOf(-0.06f, 0f, 0.06f)) add(Triple(x, 0.925f, RED))
    }

    /** Where pins can be seen: from the heads of the last row to the foot of the first pin, and a bit more. */
    fun pinArea(lane: BowlingLane, width: Int): Area {
        val first = lane.onScreen(Bowling.SPOTS.first())
        val last = lane.onScreen(Bowling.SPOTS.last())
        val half = lane.width(last.y) * 0.62f
        return Area(
            (lane.middle - half).toInt().coerceAtLeast(0), (last.y - (HEIGHT + 0.06f) * lane.width(last.y)).toInt().coerceAtLeast(0),
            (lane.middle + half).toInt().coerceAtMost(width), (first.y + 0.05f * lane.width(first.y)).toInt()
        )
    }

    /**
     * The pins that stand, and where.
     * @param sharp the [pinArea], and the lane in its pixels
     */
    fun pins(sharp: Frame, lane: BowlingLane): Map<Int, Pt> {
        // The floor may not be exactly where the sides of the lane tell.
        val unit = lane.width(lane.onScreen(Bowling.SPOTS[0]).y) / 100
        return (-4..4).map { shift -> standing(sharp, lane, shift * unit * 0.5f) }.maxByOrNull { it.second }!!.first
    }

    private fun standing(sharp: Frame, lane: BowlingLane, shift: Float): Pair<Map<Int, Pt>, Float> {
        val taken = BooleanArray(sharp.width * sharp.height)
        val found = HashMap<Int, Pt>()
        var sum = 0f
        for (i in Bowling.SPOTS.indices) {
            val spot = lane.onScreen(Bowling.SPOTS[i])
            val w = lane.width(spot.y)
            val height = HEIGHT * w
            val reach = (REACH * w).toInt()
            var best = 0f
            var at = spot
            for (dy in -1..1) for (dx in -reach..reach) {
                val x = spot.x + dx
                val y = spot.y + shift + dy
                var seen = 0
                var right = 0
                for ((u, v, kind) in points) {
                    val px = (x + u * height).toInt()
                    val py = (y - height + v * height).toInt()
                    if (px !in 0 until sharp.width || py !in 0 until sharp.height) continue
                    val k = py * sharp.width + px
                    if (taken[k]) continue
                    seen++
                    if (kind(sharp.pixels[k]) == kind) right++
                }
                if (seen < 7) continue
                // In the middle of its place, if there are several that fit.
                val score = right / seen.toFloat() - 0.002f * abs(dx)
                if (score > best) {
                    best = score
                    at = Pt(x, y)
                }
            }
            if (best < ENOUGH) continue
            sum += best - ENOUGH / 2
            // A pixel more or less does not mean that it has moved.
            found[i] = lane.onLane(Pt(at.x, at.y - shift)).takeIf { abs(it.x - Bowling.SPOTS[i].x) > 0.02f }?.let { Pt(it.x, Bowling.SPOTS[i].y) } ?: Bowling.SPOTS[i]
            // What is behind it can not be seen.
            for (py in (at.y - height).toInt().coerceAtLeast(0)..at.y.toInt().coerceAtMost(sharp.height - 1)) {
                val half = halfWidth((py - at.y + height) / height) * height + 1
                for (px in (at.x - half).toInt().coerceAtLeast(0)..(at.x + half).toInt().coerceAtMost(sharp.width - 1)) taken[py * sharp.width + px] = true
            }
        }
        return found to sum
    }

    /** Of a pin, [v] heights under its top. */
    private fun halfWidth(v: Float) = when {
        v < 0.18f -> 0.09f
        v < 0.42f -> 0.075f
        v < 0.9f -> 0.15f * (1 - 2.2f * (v - 0.68f) * (v - 0.68f) * 4)
        else -> 0.1f
    }.coerceAtLeast(0.05f)

    /** Height of a pin, in widths of the lane. */
    private const val HEIGHT = 0.323f
    /** How far a pin may have moved without falling. */
    private const val REACH = 0.05f
    private const val ENOUGH = 0.78f
}
