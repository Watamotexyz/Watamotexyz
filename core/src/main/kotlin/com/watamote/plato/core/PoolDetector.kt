package com.watamote.plato.core

import kotlin.LazyThreadSafetyMode.NONE
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where the [PoolTable] is in an image.
 * @param left where its corner is, in pixels of that image
 * @param unit pixels for one unit of the table
 */
data class PoolPlace(val left: Float, val top: Float, val unit: Float) {
    fun toImage(x: Float, y: Float) = Pt(left + x * unit, top + y * unit)
    fun toTable(p: Pt) = Pt((p.x - left) / unit, (p.y - top) / unit)

    /** The table with the power bar on its left, in a frame [width] x [height]. */
    fun area(width: Int, height: Int) = Area(
        (left - 125 * unit).toInt().coerceIn(0, width - 1), (top - 55 * unit).toInt().coerceIn(0, height - 1),
        (left + (PoolTable.WIDTH + 115) * unit).toInt().coerceIn(1, width), (top + (PoolTable.HEIGHT + 55) * unit).toInt().coerceIn(1, height)
    )

    /** The same place in the sharp image of an [area] of the frame. */
    fun inside(area: Area, scale: Float) =
        PoolPlace(left * scale - (area.left * scale).toInt(), top * scale - (area.top * scale).toInt(), unit * scale)

    /** The opposite of [inside]. */
    fun outside(area: Area, scale: Float) =
        PoolPlace((left + (area.left * scale).toInt()) / scale, (top + (area.top * scale).toInt()) / scale, unit / scale)
}

/** Where the player aims, as the game draws it. In units of the table. */
class PoolAim(val angle: Float, val ghost: Pt)

/**
 * What the sharp image of a table shows.
 * @param power how far the power bar is pulled, from 0 to 1; null without a bar: it is not my turn
 * @param inHand whether the game says that the cue ball can be moved
 */
class PoolScene(val place: PoolPlace, val balls: PoolBalls, val aim: PoolAim?, val power: Float?, val inHand: Boolean)

/** Finds the billiards table of Plato, its balls, and where the player aims. */
object PoolDetector {
    /** Middle of the black part of each of [PoolTable.pockets], and its size. */
    private val holes = arrayOf(
        floatArrayOf(-4.57f, -5.1f, 2330f), floatArrayOf(447.91f, -5.1f, 2340f),
        floatArrayOf(-17.29f, 442.45f, 1690f), floatArrayOf(460.45f, 442.45f, 1690f),
        floatArrayOf(-4.57f, 890f, 2335f), floatArrayOf(447.91f, 890f, 2340f)
    )
    private const val BLACK = 13
    /** Two of them are enough to know where the others are. */
    private val PAIRS = listOf(2 to 3, 4 to 5, 2 to 5, 3 to 4)

    /** In a [Frame] of the whole screen. */
    fun find(f: Frame): PoolPlace? {
        val w = f.width
        val dark = BooleanArray(w * f.height) { isBlack(f.pixels[it]) }
        val spots = Grid.blobs(dark, w, f.height, minArea = 100).filter {
            it.width < w / 8 && it.height < w / 8 && abs(it.width - it.height) <= max(it.width, it.height) / 3 && it.fill > 0.68f
        }
        for (a in spots) for (b in spots) for ((i, j) in PAIRS) {
            val dx = holes[j][0] - holes[i][0]
            val dy = holes[j][1] - holes[i][1]
            val unit = hypot(b.center.x - a.center.x, b.center.y - a.center.y) / hypot(dx, dy)
            if (unit * PoolTable.WIDTH < w * 0.45f || abs(b.center.x - a.center.x - dx * unit) > 1.5f || abs(b.center.y - a.center.y - dy * unit) > 1.5f) continue
            val place = PoolPlace((a.center.x + b.center.x - (holes[i][0] + holes[j][0]) * unit) / 2, (a.center.y + b.center.y - (holes[i][1] + holes[j][1]) * unit) / 2, unit)
            // The cue stick can hide one of them, and a message the upper half of the first two.
            val whole = (2..5).count { hole ->
                val at = place.toImage(holes[hole][0], holes[hole][1])
                spots.any { hypot(it.center.x - at.x, it.center.y - at.y) < 5 * unit + 1 }
            }
            if (whole >= 3 && (0..1).any { isBlack(f, place, holes[it][0], 10f) }) return place
        }
        return null
    }

    /** Whether the table is still there. */
    fun isAt(f: Frame, place: PoolPlace) = (2..5).count { isBlack(f, place, holes[it][0], holes[it][1]) } >= 3

    private fun isBlack(f: Frame, place: PoolPlace, x: Float, y: Float) =
        place.toImage(x, y).let { it.x >= 0 && it.y >= 0 && it.x < f.width && it.y < f.height && isBlack(f.at(it.x.toInt(), it.y.toInt())) }

    private fun isBlack(c: Int) = c.red <= BLACK && c.green <= BLACK && c.blue <= BLACK

    /**
     * @param image the table with every pixel of the screen
     * @param rough where the table is in it
     * @param before the balls seen a moment ago: it helps when something hides a part of them
     */
    fun read(image: Frame, rough: PoolPlace, before: PoolBalls? = null): PoolScene? {
        val (place, isBlurred) = adjust(image, rough) ?: return null
        val picture = Picture(image, place, isBlurred)
        val seen = picture.findBalls(before)
        val balls = PoolNumbers(picture).name(seen, before)
        val aim = if (0 in balls) picture.aim(balls.x[0], balls.y[0]) else null
        return PoolScene(place, balls, aim, picture.power(), picture.isInHand())
    }

    /** Only where the player aims, and with what power: it is much faster. */
    fun watch(image: Frame, place: PoolPlace, cueX: Float, cueY: Float): Pair<PoolAim?, Float?> =
        Picture(image, place).run { aim(cueX, cueY) to power() }

    /** Whether the cue ball is there. */
    fun isCueAt(image: Frame, place: PoolPlace, x: Float, y: Float): Boolean {
        val picture = Picture(image, place)
        return INNER.count { (i, k) -> picture.color(x + i * PoolTable.RADIUS, y + k * PoolTable.RADIUS).let { saturation(it) < 0.25f && brightness(it) > 0.6f } } > INNER.size * 0.8f
    }

    /** The same place, to a tenth of a pixel, and whether the image is blurred: it is part of a video. */
    private fun adjust(image: Frame, rough: PoolPlace): Pair<PoolPlace, Boolean>? {
        var shares = 0f
        val found = holes.map { (x, y, size) ->
            val at = rough.toImage(x, y)
            val reach = 45 * rough.unit
            var count = 0
            var sumX = 0L
            var sumY = 0L
            for (py in max(0, (at.y - reach).toInt())..min(image.height - 1, (at.y + reach).toInt()))
                for (px in max(0, (at.x - reach).toInt())..min(image.width - 1, (at.x + reach).toInt()))
                    if (isBlack(image.pixels[py * image.width + px])) {
                        count++
                        sumX += px
                        sumY += py
                    }
            // Partly hidden, its middle tells nothing. Blurred, its edge is less black.
            val share = count / (size * rough.unit * rough.unit)
            if (share < 0.91f || share > 1.06f) null else {
                shares += share
                Pt(sumX.toFloat() / count + 0.5f, sumY.toFloat() / count + 0.5f)
            }
        }
        val left = listOf(0, 2, 4).filter { found[it] != null }
        val right = listOf(1, 3, 5).filter { found[it] != null }
        if (left.isEmpty() || right.isEmpty()) return if (isSharpEnough(rough)) rough to false else null
        fun mean(of: List<Int>, value: (Int) -> Float) = of.map(value).average().toFloat()
        val unit = (mean(right) { found[it]!!.x } - mean(left) { found[it]!!.x }) / (mean(right) { holes[it][0] } - mean(left) { holes[it][0] })
        val all = left + right
        val place = PoolPlace(
            (mean(left) { found[it]!!.x - unit * holes[it][0] } + mean(right) { found[it]!!.x - unit * holes[it][0] }) / 2,
            mean(all) { found[it]!!.y - unit * holes[it][1] }, unit
        )
        return place to (shares / all.size < 0.985f)
    }

    private fun isSharpEnough(place: PoolPlace) = place.unit > 0.9f

    /** A ball, or the ring that the game draws where the cue ball will hit. */
    internal class Spot(val x: Float, val y: Float, val score: Float)

    /** An image seen in units of the table. */
    internal class Picture(val image: Frame, val place: PoolPlace, private val isBlurred: Boolean = false) {
        /** The least that the [outline] of a ball can be. */
        private val least = if (isBlurred) 0.28f else 0.42f
        private var outside = if (isBlurred) FAR_OUT else OUT
        private val w = image.width
        private val lights by lazy(NONE) { FloatArray(image.pixels.size) { light(image.pixels[it]) } }
        private val felt by lazy(NONE) { feltColor() }
        private val feltLight by lazy(NONE) { (felt[0] + felt[1] + felt[2]) / 3 }

        private fun light(c: Int) = (c.red + c.green + c.blue) / 3f

        private fun feltColor(): FloatArray {
            val colors = ArrayList<Int>()
            for (i in 1..19) for (k in 1..39) {
                val p = place.toImage(PoolTable.WIDTH * i / 20, PoolTable.HEIGHT * k / 40)
                colors.add(image.at(p.x.toInt(), p.y.toInt()))
            }
            val middle = colors.size / 2
            return floatArrayOf(
                colors.map { it.red }.sorted()[middle].toFloat(), colors.map { it.green }.sorted()[middle].toFloat(), colors.map { it.blue }.sorted()[middle].toFloat()
            )
        }

        private fun light(x: Float, y: Float): Float {
            val px = place.left + x * place.unit - 0.5f
            val py = place.top + y * place.unit - 0.5f
            if (px < 0 || py < 0 || px >= w - 1 || py >= image.height - 1) return 0f
            val i = px.toInt()
            val j = py.toInt()
            val fx = px - i
            val fy = py - j
            val at = j * w + i
            return (lights[at] * (1 - fx) + lights[at + 1] * fx) * (1 - fy) + (lights[at + w] * (1 - fx) + lights[at + w + 1] * fx) * fy
        }

        /** The same when only few points are needed. */
        private fun spot(x: Float, y: Float): Float {
            sum.fill(0f)
            image.blend(place.left + x * place.unit, place.top + y * place.unit, sum, 0)
            return (sum[0] + sum[1] + sum[2]) / 3
        }
        private val sum = FloatArray(3)

        fun color(x: Float, y: Float): Int = image.at((place.left + x * place.unit).toInt(), (place.top + y * place.unit).toInt())

        /** Lit more or less, the felt keeps its color. */
        fun isFelt(c: Int): Boolean {
            val sum = c.red + c.green + c.blue
            if (sum < 1.2f * feltLight || sum > 4.4f * feltLight) return false
            val whole = 3 * feltLight
            return abs(c.red.toFloat() / sum - felt[0] / whole) + abs(c.green.toFloat() / sum - felt[1] / whole) +
                abs(c.blue.toFloat() / sum - felt[2] / whole) < 0.09f
        }

        // --- Balls ---

        /** How much darker the outline of a ball is than what surrounds it, all around: 1 for a lonely one. */
        fun outline(x: Float, y: Float, points: Int): Float {
            var sum = 0f
            for (k in 0 until points) {
                val c = COS[k * (TURN / points)]
                val s = SIN[k * (TURN / points)]
                sum += ((light(x + outside * c, y + outside * s) - light(x + IN * c, y + IN * s)) / feltLight).coerceIn(-0.2f, 0.5f)
            }
            return sum / points * 2
        }

        private fun feltShare(x: Float, y: Float): Float {
            var felts = 0
            for ((i, k) in INNER) if (isFelt(color(x + i * PoolTable.RADIUS, y + k * PoolTable.RADIUS))) felts++
            return felts.toFloat() / INNER.size
        }

        fun findBalls(before: PoolBalls?): List<Spot> {
            val step = 1.5f
            val columns = ((PoolTable.WIDTH - 2 * NEAREST) / step).toInt() + 1
            val rows = ((PoolTable.HEIGHT - 2 * NEAREST) / step).toInt() + 1
            val scores = FloatArray(columns * rows)
            outline(NEAREST, NEAREST, 1) // what is lazy is not made for several threads
            // The same points, and a few more around them.
            val around = (CROSS / step).toInt()
            val wide = columns + 2 * around
            val felts = BooleanArray(wide * (rows + 2 * around))
            Parallel.map(rows + 2 * around) { r ->
                for (c in 0 until wide) felts[r * wide + c] = isFelt(color(NEAREST + (c - around) * step, NEAREST + (r - around) * step))
            }
            Parallel.map(rows) { r ->
                for (c in 0 until columns) {
                    val above = r * wide + c
                    val below = above + 2 * around * wide
                    var felt = 0
                    if (felts[above]) felt++
                    if (felts[above + 2 * around]) felt++
                    if (felts[below]) felt++
                    if (felts[below + 2 * around]) felt++
                    if (felt < 2) scores[r * columns + c] = outline(NEAREST + c * step, NEAREST + r * step, 16)
                }
            }
            val order = scores.indices.filter { scores[it] > 0.6f * least }.sortedByDescending { scores[it] }
            val tried = ArrayList<Spot>()
            val spots = ArrayList<Spot>()
            for (i in order) {
                val x = NEAREST + i % columns * step
                val y = NEAREST + i / columns * step
                if (tried.any { hypot(it.x - x, it.y - y) < 2.5f } || spots.any { it.score > SURE && hypot(it.x - x, it.y - y) < 1.5f * PoolTable.RADIUS }) continue
                val spot = refine(x, y)
                tried.add(Spot(x, y, 0f))
                if (spot.score >= least && feltShare(spot.x, spot.y) < 0.3f) spots.add(spot)
            }
            // Between balls that touch each other, something looks like one more.
            val found = ArrayList<Spot>()
            for (spot in spots.sortedByDescending { it.score }) {
                if (found.none { hypot(it.x - spot.x, it.y - spot.y) < 2 * PoolTable.RADIUS * 0.85f }) found.add(spot)
            }
            if (isBlurred) {
                // Closer to its edge, a ball is harder to see and easier to place.
                outside = OUT
                for (i in found.indices) refine(found[i].x, found[i].y).let { if (hypot(it.x - found[i].x, it.y - found[i].y) < 1.5f) found[i] = Spot(it.x, it.y, found[i].score) }
            }
            // The cue stick can hide most of a ball that was there.
            for (b in 1 until PoolTable.BALLS) {
                if (before == null || b !in before || found.any { hypot(it.x - before.x[b], it.y - before.y[b]) < PoolTable.RADIUS }) continue
                if (feltShare(before.x[b], before.y[b]) < 0.2f && outline(before.x[b], before.y[b], 48) > 0.2f) found.add(Spot(before.x[b], before.y[b], 0.2f))
            }
            return found
        }

        fun refine(x: Float, y: Float): Spot {
            var best = Spot(x, y, outline(x, y, 48))
            var step = 2f
            while (step > 0.04f) {
                var moved = false
                for (d in 0..7) {
                    val nx = best.x + step * COS[d * TURN / 8]
                    val ny = best.y + step * SIN[d * TURN / 8]
                    val score = outline(nx, ny, 48)
                    if (score > best.score) {
                        best = Spot(nx, ny, score)
                        moved = true
                    }
                }
                if (!moved) step /= 2
            }
            return best
        }

        // --- Aiming ---

        /** From 0 on the felt to 1 in the line that the game draws. */
        private fun whiteness(x: Float, y: Float): Float {
            val c = color(x, y)
            val least = min(c.red, min(c.green, c.blue))
            return ((least - 130) / 90f).coerceIn(0f, 1f)
        }

        fun aim(cueX: Float, cueY: Float): PoolAim? {
            // The white line starts at the ball; the cue stick, on the other side, has a dark end.
            var longest = 0f
            var way = 0f
            for (k in 0 until TURN) {
                var r = PoolTable.RADIUS + 3.5f
                var gap = 0
                var end = 0f
                while (gap < 4 && r < 1000) {
                    if (whiteness(cueX + r * COS[k], cueY + r * SIN[k]) > 0.6f) {
                        gap = 0
                        end = r
                    } else gap++
                    r += 1f
                }
                if (end > longest) {
                    longest = end
                    way = k * 2 * PI.toFloat() / TURN
                }
            }
            // So close to the ball that there is no room for a line.
            if (longest < PoolTable.RADIUS + 5) return ring(cueX, cueY, 24)?.let { aimAt(cueX, cueY, it) }
            // Then along it, a little further each time: a degree is a lot at the other end of the table.
            var end = min(longest, 60f)
            var ring: Pt? = null
            while (true) {
                way = straighten(cueX, cueY, way, end) ?: break
                var next = end
                var gap = 0
                while (next < 1000 && next < end * 1.6f) {
                    next += 1
                    if (whiteness(cueX + next * cos(way), cueY + next * sin(way)) > 0.5f) gap = 0 else gap++
                    if (gap == 5) ring = ring(cueX + (next - 5 + RING) * cos(way), cueY + (next - 5 + RING) * sin(way))
                    // Without a ring, something of ours may just be drawn over the line.
                    if (gap > 4 && ring != null || gap > 25) break
                }
                next -= gap
                if (next <= end + 1) break
                end = next
            }
            val ghost = ring ?: Pt(cueX + (end + RING) * cos(way), cueY + (end + RING) * sin(way))
            // A long line tells its direction better than its end.
            return if (ring != null && end < PoolTable.RADIUS + 20) aimAt(cueX, cueY, ring) else PoolAim(way, ghost)
        }

        private fun aimAt(x: Float, y: Float, ghost: Pt) = PoolAim(atan2(ghost.y - y, ghost.x - x), ghost)

        /** The direction of the white line from ([x], [y]), measured at many places up to [end]. */
        private fun straighten(x: Float, y: Float, way: Float, end: Float): Float? {
            val c = cos(way)
            val s = sin(way)
            // The line side = shift + slope * r that is closest to all of them; the shift is the error on the cue ball, a small one.
            var n = 0.4
            var sr = 0.0
            var srr = 0.0
            var so = 0.0
            var sro = 0.0
            var r = PoolTable.RADIUS + 4
            while (r < end) {
                var white = 0f
                var side = 0f
                for (k in -10..10) {
                    val off = k * 0.5f
                    val v = ((spot(x + r * c - off * s, y + r * s + off * c) - 130) / 90f).coerceIn(0f, 1f)
                    white += v
                    side += v * off
                }
                if (white > 3) {
                    val off = (side / white).toDouble()
                    n++
                    sr += r
                    srr += r * r
                    so += off
                    sro += r * off
                }
                r += 1f
            }
            val spread = n * srr - sr * sr
            return if (n < 2 || spread <= 0) null else way + ((n * sro - sr * so) / spread).toFloat()
        }

        /** The middle of the white ring that is closest to a point, if there is one within [reach]. */
        private fun ring(x: Float, y: Float, reach: Int = 6): Pt? {
            fun score(px: Float, py: Float): Float {
                var sum = 0f
                for (k in 0 until TURN step TURN / 40) {
                    val lit = spot(px + RING * COS[k], py + RING * SIN[k])
                    val around = max(spot(px + 8f * COS[k], py + 8f * SIN[k]), spot(px + 14.2f * COS[k], py + 14.2f * SIN[k]))
                    sum += ((lit - around) / 255).coerceAtLeast(-0.1f)
                }
                return sum / 40
            }
            var bestX = x
            var bestY = y
            var best = score(x, y)
            for (i in -reach..reach) for (k in -reach..reach) {
                val s = score(x + i, y + k)
                if (s > best) {
                    best = s
                    bestX = x + i
                    bestY = y + k
                }
            }
            if (best < 0.17f) return null
            var step = 0.5f
            while (step > 0.03f) {
                var moved = false
                for (d in 0..7) {
                    val nx = bestX + step * COS[d * TURN / 8]
                    val ny = bestY + step * SIN[d * TURN / 8]
                    val s = score(nx, ny)
                    if (s > best) {
                        best = s
                        bestX = nx
                        bestY = ny
                        moved = true
                    }
                }
                if (!moved) step /= 2
            }
            return Pt(bestX, bestY)
        }

        // --- Power ---

        /** A message as wide as the table, above it: it is the one that says to drag the cue ball. */
        fun isInHand() = MESSAGE.all { (x, y) -> color(x, y).let { it.near(22, 27, 30, 15) } } && (-60..500).count { light(color(it.toFloat(), -35f)) > 170 } > 20

        /** The bar is only there while I can play: green at the top, red at the bottom, dim until it is pulled. */
        fun power(): Float? {
            for ((height, low, high) in BAR_HUES) for (x in BAR_SIDES) {
                val c = color(x, PoolPower.TOP + height * (PoolPower.BOTTOM - PoolPower.TOP))
                if (saturation(c) < 0.75f || hue(c) !in low..high) return null
            }
            // The end of the cue stick in the middle of the bar: black, then white.
            var y = PoolPower.REST - 8
            while (y < PoolPower.BOTTOM) {
                if (light(color(PoolPower.X, y)) > 150 && light(color(PoolPower.X, y + 3)) > 150 && light(color(PoolPower.X, y - 3)) < 70 && saturation(color(PoolPower.X, y + 2)) < 0.25f) {
                    return ((y - PoolPower.REST) / (PoolPower.BOTTOM - PoolPower.REST)).coerceIn(0f, 1f)
                }
                y += 0.5f
            }
            return null
        }
    }

    private const val TURN = 720
    private val COS = FloatArray(TURN) { cos(it * 2 * PI / TURN).toFloat() }
    private val SIN = FloatArray(TURN) { sin(it * 2 * PI / TURN).toFloat() }
    /** Just outside a ball, and in the dark line around it. */
    private const val OUT = 14.8f
    private const val IN = 13.4f
    /** The same when the dark line is blurred. */
    private const val FAR_OUT = 16.4f
    /** The [Picture.outline] that nothing else than a ball has. */
    private const val SURE = 0.55f
    /** The middle of a ball cannot be closer to a cushion. */
    private const val NEAREST = 11.5f
    /** Radius of the white ring. */
    private const val RING = 11.3f
    private val INNER = (-3..3).flatMap { i -> (-3..3).map { k -> i * 0.22f to k * 0.22f } }.filter { (i, k) -> sqrt(i * i + k * k) < 0.7f }
    /** From the middle of a ball to four points of it. */
    private const val CROSS = 6f
    private val MESSAGE = listOf(-106f to -22f, -106f to -40f, 548f to -22f, 548f to -40f, 200f to -20f)
    private val BAR_SIDES = floatArrayOf(-104f, -84f)
    private val BAR_HUES = listOf(Triple(0.05f, 50f, 100f), Triple(0.43f, 15f, 65f), Triple(0.94f, 0f, 30f))
}

/** Where the power bar is, in units of the table. */
object PoolPower {
    const val X = -93.5f
    const val TOP = 443f
    const val BOTTOM = 897f
    /** Where the white end of the stick is when nobody touches it. */
    const val REST = 456.5f

    /** Where it is for a power from 0 to 1. */
    fun height(power: Float) = REST + power * (BOTTOM - REST)
}
