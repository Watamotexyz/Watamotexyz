package com.watamote.plato.core

import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

enum class Ending { HOLE, PORTAL, STOP }

class Plan(
    /** Ball path for the recommended shot: ball, rebounds, then hole, portal or stop point. */
    val shot: List<Pt>,
    val ending: Ending,
    val bounces: Int,
    /** How far the ball must be able to roll, in frame pixels: a little more than up to a hole. */
    val reach: Float,
    /** Chance that a normally steady hand gets this result. */
    val chance: Float,
    /** First leg of [shot] that relies on a guess (arrow carpet), or -1. */
    val uncertainFrom: Int,
    /** Portal where the ball should come out, for [Ending.PORTAL]. */
    val exit: Pt?,
    /** The shot expected after this one. */
    val next: List<Pt>
)

/**
 * Picks the shot that leaves the fewest strokes to play, counting on a human aim: every shot is
 * judged together with its slightly missed versions.
 *
 * Rebounds are perfect mirrors, as measured on real shots. Arrow carpets are treadmills: they move
 * the ball along while it rolls over them, and carry it off when it stops there. Where a portal
 * comes out is a guess.
 */
object ShotPlanner {
    fun plan(scene: Scene, power: PowerModel = PowerModel()): Plan? {
        val ball = scene.ball ?: return null
        if (scene.holes.isEmpty()) return null
        val course = Course(
            scene, ball, power.range(scene.ground), power.belt, power.beltDoubt, power.strengthDoubt(scene.ground)
        )
        course.study()
        val first = course.best(ball, FINE) ?: return null
        val after = first.landing?.let { course.best(it, COARSE) }
        return Plan(
            shot = first.points, ending = first.ending, bounces = first.bounces, reach = first.reach,
            chance = first.chance, uncertainFrom = first.uncertainFrom,
            exit = if (first.ending == Ending.PORTAL) first.landing else null,
            next = after?.points.orEmpty()
        )
    }

    /**
     * Distance rolled by a shot aimed at [angle] that came to rest at [rest]; null when the walls
     * alone do not explain it.
     */
    fun rolled(scene: Scene, angle: Float, rest: Pt, range: Float): Float? {
        val ball = scene.ball ?: return null
        val course = Course(scene, ball, range * 1.6f)
        val path = Path()
        var best = 9f
        var length: Float? = null
        for (i in -6..6) {
            course.roll(ball.x, ball.y, angle + i * 0.25f * DEGREE, MAX_BOUNCES, path)
            path.walk(2f) { x, y, s ->
                val miss = hypot(x - rest.x, y - rest.y) + abs(i) * 0.3f
                if (s >= 20f && miss < best && (path.carpetAt < 0f || s < path.carpetAt)) {
                    best = miss
                    length = s
                }
            }
        }
        return length
    }

    /** Treadmill strength that explains where a shot over a carpet ended, or null. */
    fun belt(scene: Scene, angle: Float, distance: Float, rest: Pt): Float? {
        val ball = scene.ball ?: return null
        val path = Path()
        var best = 14f
        var found: Float? = null
        for (belt in floatArrayOf(10f, 15f, 22f, 33f, 50f, 75f, 110f, 165f, 250f)) {
            val course = Course(scene, ball, distance, belt)
            course.play(ball.x, ball.y, angle, distance, path)
            if (path.carpetAt < 0f || path.end != End.SPENT) continue
            val miss = hypot(path.x[path.legs] - rest.x, path.y[path.legs] - rest.y)
            if (miss < best) {
                best = miss
                found = belt
            }
        }
        return found
    }

    private class Candidate(
        val points: List<Pt>,
        val ending: Ending,
        val bounces: Int,
        val reach: Float,
        val chance: Float,
        val uncertainFrom: Int,
        /** Where the next shot is played from; null once in the hole. */
        val landing: Pt?
    )

    private enum class End { HOLE, PORTAL, SOFT, WATER, SPENT }

    /** One rolled path, reused to avoid allocations. */
    private class Path {
        var x = FloatArray(8)
        var y = FloatArray(8)
        var at = FloatArray(8)
        var legs = 0
        var bounces = 0
        var end = End.SPENT
        var target = -1
        /** Rolled distance when first entering an arrow carpet, or -1. */
        var carpetAt = -1f
        var carpetLength = 0f
        /** How far carpets moved the ball. */
        var carried = 0f
        /** Rolled distance when first hitting the corner of a wall, or -1. */
        var cornerAt = -1f
        val length get() = at[legs]

        fun start(px: Float, py: Float) {
            x[0] = px
            y[0] = py
            at[0] = 0f
            legs = 0
            bounces = 0
            target = -1
            carpetAt = -1f
            carpetLength = 0f
            carried = 0f
            cornerAt = -1f
        }

        fun add(px: Float, py: Float, distance: Float) {
            legs++
            if (legs == x.size) {
                x = x.copyOf(legs * 2)
                y = y.copyOf(legs * 2)
                at = at.copyOf(legs * 2)
            }
            x[legs] = px
            y[legs] = py
            at[legs] = distance
        }

        fun legAt(s: Float): Int {
            var leg = 0
            while (leg < legs - 1 && at[leg + 1] < s) leg++
            return leg
        }

        inline fun <T> pointAt(s: Float, use: (Float, Float) -> T): T {
            val leg = legAt(s)
            val span = at[leg + 1] - at[leg]
            val t = if (span > 0f) ((s - at[leg]) / span).coerceIn(0f, 1f) else 0f
            return use(x[leg] + (x[leg + 1] - x[leg]) * t, y[leg] + (y[leg + 1] - y[leg]) * t)
        }

        inline fun walk(step: Float, visit: (Float, Float, Float) -> Unit) {
            var s = step
            while (s <= length) {
                pointAt(s) { px, py -> visit(px, py, s) }
                s += step
            }
        }

        fun points(until: Float): List<Pt> {
            val out = ArrayList<Pt>()
            for (i in 0..legs) if (at[i] < until - 0.5f) out.add(Pt(x[i], y[i]))
            pointAt(until) { px, py -> out.add(Pt(px, py)) }
            return out
        }
    }

    /**
     * @param range distance rolled at full strength, in frame pixels
     * @param belt see [PowerModel.belt]
     * @param strengthDoubt relative error to expect on the distance rolled
     */
    private class Course(
        val scene: Scene, ball: Pt, val range: Float,
        val belt: Float = 0f, val beltDoubt: Float = 1f, val strengthDoubt: Float = 0f
    ) {
        private val w = scene.width
        private val h = scene.height
        /** Where the center of the ball cannot be because of a wall. */
        private val solid: BooleanArray
        private val soft: BooleanArray
        /** Pixels that can be rolled in any direction before anything happens. */
        private val room: ByteArray
        private val holeAt = ByteArray(w * h)
        private val portalAt = ByteArray(w * h)
        private val exits: IntArray

        private val columns = (w + CELL - 1) / CELL
        private val rows = (h + CELL - 1) / CELL
        /** Expected number of strokes left from each cell. */
        private val strokes = FloatArray(columns * rows) { UNKNOWN }
        private val smooth = FloatArray(columns * rows) { UNKNOWN }
        /** Where a ball stopping in a cell really ends up: arrow carpets carry it. */
        private val settledX = FloatArray(columns * rows)
        private val settledY = FloatArray(columns * rows)
        private val portalCost: FloatArray

        init {
            solid = Grid.within(scene.walls, w, h, (scene.ballRadius * 3).toInt())
            soft = Grid.dilate(scene.obstacles, w, h, (scene.ballRadius - 1).toInt())
            disk(ball, scene.ballRadius + 2) {
                if (!scene.walls[it]) solid[it] = false
                soft[it] = false
            }
            scene.holes.forEachIndexed { i, hole ->
                disk(hole, CAPTURE) {
                    holeAt[it] = (i + 1).toByte()
                    solid[it] = false
                    soft[it] = false
                }
            }
            exits = portalExits()
            scene.portals.forEachIndexed { i, portal ->
                disk(portal, PORTAL_CAPTURE) {
                    if (exits[i] >= 0) portalAt[it] = (i + 1).toByte() else soft[it] = true
                }
            }
            val event = Grid.distance(
                BooleanArray(w * h) {
                    solid[it] || soft[it] || scene.water[it] || isCarpetEdge(it) ||
                        holeAt[it].toInt() != 0 || portalAt[it].toInt() != 0
                }, w, h
            )
            room = ByteArray(w * h) { (event[it] * 0.316f - 1f).toInt().coerceIn(1, 100).toByte() }
            portalCost = FloatArray(scene.portals.size) { UNKNOWN }
        }

        private fun isCarpetEdge(i: Int): Boolean {
            val zone = scene.carpets[i]
            if (zone.toInt() == 0) return false
            return i % w == 0 || i % w == w - 1 || i < w || i >= w * (h - 1) ||
                scene.carpets[i - 1] != zone || scene.carpets[i + 1] != zone ||
                scene.carpets[i - w] != zone || scene.carpets[i + w] != zone
        }

        private inline fun disk(p: Pt, r: Float, use: (Int) -> Unit) {
            for (y in (p.y - r).toInt().coerceAtLeast(0)..(p.y + r).toInt().coerceAtMost(h - 1)) {
                for (x in (p.x - r).toInt().coerceAtLeast(0)..(p.x + r).toInt().coerceAtMost(w - 1)) {
                    if (hypot(x + 0.5f - p.x, y + 0.5f - p.y) <= r) use(y * w + x)
                }
            }
        }

        private fun index(x: Float, y: Float) =
            y.toInt().coerceIn(0, h - 1) * w + x.toInt().coerceIn(0, w - 1)

        private fun cell(x: Float, y: Float) =
            (y.toInt() / CELL).coerceIn(0, rows - 1) * columns + (x.toInt() / CELL).coerceIn(0, columns - 1)

        private fun centerX(cell: Int) = (cell % columns + 0.5f) * CELL
        private fun centerY(cell: Int) = (cell / columns + 0.5f) * CELL
        private fun isFree(x: Float, y: Float) = index(x, y).let { !solid[it] && !scene.water[it] }

        /**
         * A portal leads to another part of the course when there is one, closest to a hole;
         * otherwise to the furthest portal. -1 when it leads nowhere we can see.
         */
        private fun portalExits(): IntArray {
            val portals = scene.portals
            if (portals.isEmpty()) return IntArray(0)
            val region = IntArray(w * h)
            Grid.blobs(BooleanArray(w * h) { !solid[it] }, w, h, 50)
                .forEachIndexed { i, blob -> blob.pixels.forEach { region[it] = i + 1 } }
            fun regionOf(p: Pt) = region[index(p.x, p.y)]
            fun toHole(p: Pt) = scene.holes.minOf { hypot(p.x - it.x, p.y - it.y) } +
                if (scene.holes.any { regionOf(it) == regionOf(p) }) 0f else 5000f
            return IntArray(portals.size) { i ->
                val others = portals.indices.filter { it != i }
                val elsewhere = others.filter { regionOf(portals[it]) != regionOf(portals[i]) }
                if (elsewhere.isNotEmpty()) elsewhere.minByOrNull { toHole(portals[it]) }!!
                else others.maxByOrNull { hypot(portals[it].x - portals[i].x, portals[it].y - portals[i].y) } ?: -1
            }
        }

        /** The wall met at a blocked point: the outward normal, and whether it is a corner. */
        private class Face(val n: Pt?, val corner: Boolean)

        /** Filled on demand: the same few places are hit over and over. */
        private val faces = arrayOfNulls<Face>(w * h)

        private fun face(x: Float, y: Float): Face {
            val i = index(x, y)
            faces[i]?.let { return it }
            val n = normal(i % w, i / w, NORMAL_RADIUS)
            // Nothing is shared but complete, immutable objects: two threads may both compute one.
            return Face(n, n != null && isCorner(i % w, i / w, n)).also { faces[i] = it }
        }

        /** Points to where the free ground lies. */
        private fun normal(x: Int, y: Int, radius: Int): Pt? {
            var nx = 0f
            var ny = 0f
            for (dy in -radius..radius) for (dx in -radius..radius) {
                if (dx * dx + dy * dy > radius * radius) continue
                if (solid[(y + dy).coerceIn(0, h - 1) * w + (x + dx).coerceIn(0, w - 1)]) {
                    nx -= dx
                    ny -= dy
                }
            }
            val len = hypot(nx, ny)
            if (len < 1e-3f) return null
            // Nearly all walls follow the axes: do not let pixel noise tilt them.
            if (abs(nx) > 0.96f * len) return Pt(if (nx > 0) 1f else -1f, 0f)
            if (abs(ny) > 0.96f * len) return Pt(0f, if (ny > 0) 1f else -1f)
            return Pt(nx / len, ny / len)
        }

        /** A slanted wall looks the same from further away, a corner does not. */
        private fun isCorner(x: Int, y: Int, n: Pt): Boolean {
            if (n.x == 0f || n.y == 0f) return false
            val wide = normal(x, y, NORMAL_RADIUS * 2) ?: return true
            return wide.x * n.x + wide.y * n.y < 0.98f
        }

        /** Straight lines and rebounds up to [range], as if carpets did not move. */
        fun roll(fromX: Float, fromY: Float, angle: Float, maxBounces: Int, path: Path, skip: Float = 0f) {
            var x = fromX
            var y = fromY
            var dx = cos(angle)
            var dy = sin(angle)
            var length = 0f
            var bounces = 0
            var leaving = portalAt[index(x, y)].toInt() // the ball just came out of this one
            path.start(x, y)
            while (true) {
                val here = index(x, y)
                val step = minOf(if (length < skip) 1f else room[here].toFloat(), range - length)
                if (step <= 0f) {
                    path.end = End.SPENT
                    break
                }
                val nx = x + dx * step
                val ny = y + dy * step
                val there = index(nx, ny)
                if (solid[there]) {
                    val face = face(nx, ny)
                    val n = face.n
                    val dot = if (n != null) dx * n.x + dy * n.y else 0f
                    if (n == null || dot >= 0f || bounces >= maxBounces) {
                        path.end = End.SPENT
                        break
                    }
                    if (path.cornerAt < 0f && face.corner) path.cornerAt = length
                    dx -= 2f * dot * n.x
                    dy -= 2f * dot * n.y
                    bounces++
                    path.bounces = bounces
                    path.add(x, y, length)
                    if (solid[index(x + dx, y + dy)]) { // a corner sends it straight back
                        path.end = End.SPENT
                        return
                    }
                    continue
                }
                x = nx
                y = ny
                length += step
                if (scene.carpets[there].toInt() != 0) {
                    if (path.carpetAt < 0f) path.carpetAt = length
                    path.carpetLength += step
                }
                if (length <= skip) continue
                val portal = portalAt[there].toInt()
                if (portal != leaving) leaving = 0
                path.end = when {
                    holeAt[there].toInt() != 0 -> End.HOLE.also { path.target = holeAt[there] - 1 }
                    portal != leaving -> End.PORTAL.also { path.target = portal - 1 }
                    soft[there] -> End.SOFT
                    scene.water[there] -> End.WATER
                    else -> continue
                }
                break
            }
            path.add(x, y, length)
        }

        /**
         * A shot strong enough to roll [reach] on still ground, with moving carpets. Friction slows
         * the ball in proportion to its speed, so its speed is given by what is left to roll.
         */
        fun play(fromX: Float, fromY: Float, angle: Float, reach: Float, path: Path, belt: Float = this.belt) {
            var x = fromX
            var y = fromY
            var dx = cos(angle)
            var dy = sin(angle)
            var rolled = 0f
            var length = 0f
            var drawn = 0f
            var guard = 0
            var leaving = portalAt[index(x, y)].toInt()
            path.start(x, y)
            path.end = End.SPENT
            while (guard++ < 4000) {
                val here = index(x, y)
                val zone = scene.carpets[here].toInt()
                val push = if (zone != 0) scene.pushes[zone - 1] else STILL
                val moving = push.x != 0f || push.y != 0f
                val rest = reach - rolled
                var stepX: Float
                var stepY: Float
                if (rest < 1.5f) {
                    if (!moving) break
                    stepX = push.x
                    stepY = push.y
                    path.carried += 1f
                } else {
                    val step = minOf(if (zone != 0) 1.5f else room[here].toFloat(), rest)
                    val drift = if (moving) minOf(belt * step / rest, 1.5f) else 0f
                    stepX = dx * step + push.x * drift
                    stepY = dy * step + push.y * drift
                    path.carried += drift
                    rolled += step
                }
                if (solid[index(x + stepX, y + stepY)]) {
                    val face = face(x + stepX, y + stepY)
                    val n = face.n ?: break
                    val dot = dx * n.x + dy * n.y
                    if (rest >= 1.5f && dot < 0f) {
                        if (path.bounces >= MAX_BOUNCES) break
                        if (path.cornerAt < 0f && face.corner) path.cornerAt = length
                        dx -= 2f * dot * n.x
                        dy -= 2f * dot * n.y
                        path.bounces++
                        path.add(x, y, length)
                        drawn = length
                        if (solid[index(x + dx, y + dy)]) break
                        continue
                    }
                    // The carpet presses the ball against the wall: it can only slide along.
                    val into = stepX * n.x + stepY * n.y
                    stepX -= into * n.x
                    stepY -= into * n.y
                    if (hypot(stepX, stepY) < 0.2f || solid[index(x + stepX, y + stepY)]) break
                }
                x += stepX
                y += stepY
                length += hypot(stepX, stepY)
                val there = index(x, y)
                if (zone != 0) {
                    if (path.carpetAt < 0f) path.carpetAt = length
                    if (length - drawn >= 8f) {
                        path.add(x, y, length)
                        drawn = length
                    }
                }
                val portal = portalAt[there].toInt()
                if (portal != leaving) leaving = 0
                path.end = when {
                    holeAt[there].toInt() != 0 -> End.HOLE.also { path.target = holeAt[there] - 1 }
                    portal != leaving -> End.PORTAL.also { path.target = portal - 1 }
                    soft[there] -> End.SOFT
                    scene.water[there] -> End.WATER
                    else -> continue
                }
                break
            }
            path.add(x, y, length)
        }

        private fun chance(length: Float, bounces: Int, carpet: Float, radius: Float): Float {
            val spread = sqrt(length * length * AIM_ERROR * AIM_ERROR + bounces * BOUNCE_ERROR * BOUNCE_ERROR)
            val z = radius / (1.4142f * spread)
            val inside = sqrt(1f - exp(-z * z * (1.2732f + 0.147f * z * z) / (1f + 0.147f * z * z)))
            return inside * exp(-carpet * CARPET_DOUBT)
        }

        // --- How good is it to stop somewhere? ---

        fun study() {
            settle()
            walkingEstimate()
            for (hole in scene.holes) spread(hole, CAPTURE, 0f)
            repeat(2) {
                blur()
                for (i in scene.portals.indices) {
                    if (exits[i] < 0) continue
                    val out = scene.portals[exits[i]]
                    val cost = PORTAL_DOUBT + around(out)
                    if (cost < portalCost[i] - 0.05f) {
                        portalCost[i] = cost
                        spread(scene.portals[i], PORTAL_CAPTURE, cost)
                    }
                }
                blur()
                playOn()
            }
            blur()
        }

        /** Follows the arrow carpets from every cell. */
        private fun settle() {
            for (c in strokes.indices) {
                var x = centerX(c)
                var y = centerY(c)
                var last: Pt? = null
                var steps = 0
                while (steps++ < 700) {
                    val i = index(x, y)
                    if (holeAt[i].toInt() != 0 || portalAt[i].toInt() != 0) break
                    val zone = scene.carpets[i].toInt()
                    var push = if (zone != 0) scene.pushes[zone - 1] else break
                    if (push.x == 0f && push.y == 0f) break
                    last = push
                    if (solid[index(x + push.x, y + push.y)]) {
                        val n = face(x + push.x, y + push.y).n ?: break
                        val dot = push.x * n.x + push.y * n.y
                        push = Pt(push.x - dot * n.x, push.y - dot * n.y)
                        if (hypot(push.x, push.y) < 0.2f || solid[index(x + push.x, y + push.y)]) break
                    }
                    x += push.x
                    y += push.y
                }
                // It leaves the carpet with some speed.
                if (last != null && scene.carpets[index(x, y)].toInt() == 0) {
                    var glide = 0
                    while (glide++ < 12 && isFree(x + last.x, y + last.y)) {
                        x += last.x
                        y += last.y
                    }
                }
                settledX[c] = x
                settledY[c] = y
            }
        }

        /** Rough upper estimate everywhere, so that there is always a direction to go. */
        private fun walkingEstimate() {
            val queue = ArrayDeque<Int>()
            fun reach(c: Int, value: Float) {
                if (value < strokes[c]) {
                    strokes[c] = value
                    queue.add(c)
                }
            }
            scene.holes.forEach { reach(cell(it.x, it.y), 3f) }
            while (queue.isNotEmpty()) {
                val c = queue.removeFirst()
                val cx = c % columns
                val cy = c / columns
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = cx + dx
                    val ny = cy + dy
                    if ((dx == 0 && dy == 0) || nx !in 0 until columns || ny !in 0 until rows) continue
                    val n = ny * columns + nx
                    if (!isFree(centerX(n), centerY(n))) continue
                    val cost = (if (dx != 0 && dy != 0) 1.4f else 1f) * CELL / 150f
                    reach(n, strokes[c] + cost * if (soft[index(centerX(n), centerY(n))]) 4f else 1f)
                }
                for (i in scene.portals.indices) {
                    if (exits[i] < 0) continue
                    val out = scene.portals[exits[i]]
                    if (cell(out.x, out.y) == c) reach(cell(scene.portals[i].x, scene.portals[i].y), strokes[c] + 0.5f)
                }
            }
        }

        /** Rolls backwards from a target: whatever is crossed can be sent back into it. */
        private fun spread(target: Pt, radius: Float, cost: Float) {
            val parts = arrayOfNulls<FloatArray>(16)
            everywhere(parts.size) { part ->
                val path = Path()
                val found = FloatArray(strokes.size) { UNKNOWN }
                for (i in part until 1440 step parts.size) {
                    roll(target.x, target.y, i * 2f * PI.toFloat() / 1440, 3, path, skip = radius + 1f)
                    path.walk(5f) { x, y, s ->
                        val carpet = if (path.carpetAt in 0f..s) minOf(path.carpetLength, s - path.carpetAt) else 0f
                        val value = 1f + cost + (1f - chance(s, path.legAt(s), carpet, radius)) * MISS
                        val c = cell(x, y)
                        if (value < found[c]) found[c] = value
                    }
                }
                parts[part] = found
            }
            for (found in parts) for (c in strokes.indices) strokes[c] = minOf(strokes[c], found!![c])
        }

        /** Improves cells from where one more stroke gives a better position. */
        private fun playOn() {
            fun improvable(c: Int): Boolean {
                val x = centerX(c)
                val y = centerY(c)
                return strokes[c] > 2.2f && isFree(x, y) && !soft[index(x, y)]
            }
            // One cell out of two, like the black squares of a chessboard...
            everywhere(rows) { row ->
                val path = Path()
                for (c in row * columns + row % 2 until (row + 1) * columns step 2) {
                    if (!improvable(c)) continue
                    var i = 0
                    while (i < 40 && strokes[c] > 2.2f) {
                        // Spread out from the start: a good direction is found sooner.
                        roll(centerX(c), centerY(c), i * 17 % 40 * 2f * PI.toFloat() / 40, 1, path)
                        path.walk(10f) { px, py, _ ->
                            val value = 1.12f + worth(px, py)
                            if (value < strokes[c]) strokes[c] = value
                        }
                        i++
                    }
                }
            }
            // ...and the white ones follow their neighbours.
            for (c in strokes.indices) {
                val cx = c % columns
                val cy = c / columns
                if ((cx + cy) % 2 == 0 || !improvable(c)) continue
                var sum = 0f
                var count = 0
                for (n in intArrayOf(c - 1, c + 1, c - columns, c + columns)) {
                    if (n in strokes.indices && isFree(centerX(n), centerY(n))) {
                        sum += strokes[n]
                        count++
                    }
                }
                if (count > 0) strokes[c] = minOf(strokes[c], sum / count + 0.02f)
            }
        }

        private fun blur() {
            for (c in strokes.indices) {
                var sum = 0f
                var count = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = c % columns + dx
                    val ny = c / columns + dy
                    if (nx !in 0 until columns || ny !in 0 until rows) continue
                    val v = strokes[ny * columns + nx]
                    if (v < UNKNOWN) {
                        sum += v
                        count++
                    }
                }
                smooth[c] = when {
                    count == 0 -> UNKNOWN
                    // The center of this cell is in a wall, but the ball can still touch that wall.
                    strokes[c] >= UNKNOWN -> sum / count + 0.05f
                    else -> (strokes[c] + sum / count) / 2f
                }
            }
        }

        /** Strokes left once the ball stops at a point, carried by a carpet if there is one. */
        private fun worth(x: Float, y: Float): Float {
            if (scene.carpets[index(x, y)].toInt() == 0) return smooth[cell(x, y)]
            val c = cell(x, y)
            val i = index(settledX[c], settledY[c])
            return CARPET_COST + when {
                holeAt[i].toInt() != 0 -> 0f
                portalAt[i].toInt() != 0 -> portalCost[portalAt[i] - 1]
                else -> smooth[cell(settledX[c], settledY[c])]
            }
        }

        private fun around(p: Pt): Float {
            var sum = 0f
            var count = 0
            for (c in smooth.indices) {
                if (smooth[c] < UNKNOWN && hypot(centerX(c) - p.x, centerY(c) - p.y) <= 45f) {
                    sum += smooth[c]
                    count++
                }
            }
            return if (count > 0) sum / count else UNKNOWN
        }

        // --- The shot itself ---

        fun best(from: Pt, angles: Int): Candidate? {
            val home = smooth[cell(from.x, from.y)].coerceAtMost(4f)
            val turn = 2f * PI.toFloat() / angles
            val reaches = generateSequence(14f) { it * STRENGTH_STEP }.takeWhile { it < range }.toList() + range
            val levels = reaches.size

            // Strokes left after each angle and strength, played perfectly.
            val left = FloatArray(angles * levels)
            val fuss = FloatArray(angles * levels)
            val belts = if (beltDoubt > 1f) floatArrayOf(belt / beltDoubt, belt, belt * beltDoubt) else floatArrayOf(belt)
            everywhere(angles / 2) { pair ->
                val straight = Path()
                val played = Path()
                val guessed = BooleanArray(levels)
                for (i in pair * 2..pair * 2 + 1) {
                    roll(from.x, from.y, i * turn, MAX_BOUNCES, straight)
                    for (k in 0 until levels) {
                        val reach = reaches[k]
                        val at = i * levels + k
                        if (straight.carpetAt < 0f || reach <= straight.carpetAt) {
                            left[at] = outcome(straight, reach, false, home)
                            fuss[at] = fuss(straight.legAt(reach), straight.cornerAt in 0f..reach, 0f)
                        } else if (i % 2 == 1 && guessed[k]) {
                            // Slow to play and only guessed anyway: the angle next to it will do.
                            left[at] = left[at - levels]
                            fuss[at] = fuss[at - levels]
                        } else {
                            guessed[k] = true
                            for (b in belts) {
                                play(from.x, from.y, i * turn, reach, played, b)
                                left[at] += outcome(played, reach, true, home) / belts.size
                                fuss[at] += fuss(played.bounces, played.cornerAt >= 0f, played.carried) / belts.size
                            }
                        }
                    }
                }
            }

            // Then with an unsteady hand: neighbours in angle and strength count too.
            val steady = FloatArray(angles * levels)
            val reachWeights = bell(strengthDoubt / ln(STRENGTH_STEP))
            for (i in 0 until angles) for (k in 0 until levels) {
                var sum = 0f
                for (j in reachWeights.indices) {
                    val near = (k + j - reachWeights.size / 2).coerceIn(0, levels - 1)
                    sum += reachWeights[j] * left[i * levels + near]
                }
                steady[i * levels + k] = sum
            }
            val weights = bell(AIM_ERROR / turn)
            var best = -1
            var bestScore = Float.MAX_VALUE
            for (i in 0 until angles) for (k in 0 until levels) {
                val at = i * levels + k
                if (left[at] >= bestScore) continue
                var sum = fuss[at] + 0.0002f * reaches[k]
                for (j in weights.indices) {
                    sum += weights[j] * steady[(i + j - weights.size / 2 + angles) % angles * levels + k]
                    if (sum >= bestScore) break
                }
                if (sum < bestScore) {
                    bestScore = sum
                    best = at
                }
            }
            if (best < 0) return null
            return candidate(from, best / levels * turn, reaches[best % levels], turn)
        }

        /** Every rebound adds up small errors, a corner a big one, and carpets are only guessed. */
        private fun fuss(bounces: Int, corner: Boolean, carried: Float) =
            0.12f * bounces + (if (corner) 0.4f else 0f) + minOf(0.01f * carried, 0.3f)

        /** Gaussian weights with their middle at the center, adding up to 1. */
        private fun bell(sigma: Float): FloatArray {
            val half = (2.5f * sigma).toInt().coerceAtLeast(1)
            val w = FloatArray(2 * half + 1) { exp(-((it - half) / sigma.coerceAtLeast(0.3f)).let { z -> z * z } / 2f) }
            val total = w.sum()
            return FloatArray(w.size) { w[it] / total }
        }

        /** Strokes left at the end of [p] for a ball able to roll [reach]. */
        private fun outcome(p: Path, reach: Float, complete: Boolean, home: Float): Float {
            if (!complete && reach < p.length) return p.pointAt(reach) { x, y -> worth(x, y) }
            val excess = (reach - p.length).coerceAtLeast(0f) / range
            return when (p.end) {
                // A ball that arrives too fast may jump over.
                End.HOLE -> minOf(JUMP * excess * excess, 1f)
                // It may come out with the speed it had, who knows where to.
                End.PORTAL -> portalCost[p.target] + 0.4f * excess
                End.SOFT -> SOFT_COST + p.pointAt(p.length) { x, y -> worth(x, y) }
                End.WATER -> home + 1.5f
                End.SPENT ->
                    // Rebounds were cut short: past that point nothing is known.
                    if (!complete && reach > p.length + 1f) home + 0.5f
                    else p.pointAt(p.length) { x, y -> worth(x, y) }
            }
        }

        private fun candidate(from: Pt, angle: Float, reach: Float, turn: Float): Candidate {
            val p = Path()
            play(from.x, from.y, angle, reach, p)
            val end = p.end
            val target = p.target
            val rebounds = p.bounces
            var aim = angle
            var chance = 1f
            if (end == End.HOLE || end == End.PORTAL) {
                // Aim at the middle of the angles that work, not at the first one found.
                val fine = 0.1f * DEGREE
                fun works(i: Int): Boolean {
                    play(from.x, from.y, angle + i * fine, reach, p)
                    return p.end == end && p.target == target && p.bounces == rebounds
                }
                var low = 0
                var high = 0
                while (low > -100 && works(low - 1)) low--
                while (high < 100 && works(high + 1)) high++
                aim = angle + (low + high) / 2f * fine
                chance = chance((high - low) / 2f * fine, rebounds)
                play(from.x, from.y, aim, reach, p)
                if (p.end != end) play(from.x, from.y, angle, reach, p)
            }

            val points = (0..p.legs).map { Pt(p.x[it], p.y[it]) }.toMutableList()
            val uncertain = if (p.carpetAt >= 0f) p.legAt(p.carpetAt) else -1
            return when (p.end) {
                End.HOLE -> {
                    points[points.size - 1] = scene.holes[p.target]
                    Candidate(points, Ending.HOLE, p.bounces, reach, chance, uncertain, null)
                }
                End.PORTAL -> {
                    points[points.size - 1] = scene.portals[p.target]
                    Candidate(points, Ending.PORTAL, p.bounces, reach, chance, uncertain, scene.portals[exits[p.target]])
                }
                else -> Candidate(points, Ending.STOP, p.bounces, reach, chance, uncertain, points.last())
            }
        }

        /** Odds that an aim off by a normal amount stays within [margin] radians. */
        private fun chance(margin: Float, bounces: Int): Float {
            val z = margin / (1.4142f * AIM_ERROR)
            return sqrt(1f - exp(-z * z * (1.2732f + 0.147f * z * z) / (1f + 0.147f * z * z))) * exp(-0.05f * bounces)
        }
    }

    /** Shares independent pieces of work between the processor cores: phones are slow. */
    private fun everywhere(count: Int, work: (Int) -> Unit) =
        IntStream.range(0, count).parallel().forEach { work(it) }

    private const val DEGREE = (PI / 180).toFloat()
    private const val FINE = 720
    private const val COARSE = 360
    private const val MAX_BOUNCES = 5
    private const val STRENGTH_STEP = 1.1f
    private val STILL = Pt(0f, 0f)
    private const val CELL = 10
    private const val NORMAL_RADIUS = 5
    private const val CAPTURE = 6.5f // the ball drops when its center comes this close
    private const val PORTAL_CAPTURE = 10f
    private const val AIM_ERROR = 0.02f // radians, a finger on a phone
    private const val BOUNCE_ERROR = 3f
    private const val MISS = 1.3f // extra strokes after a failed attempt
    /** Chance to jump over a hole: 3 % with a tenth of the full speed left, 1 in 4 with a third. */
    private const val JUMP = 2.5f
    private const val SOFT_COST = 0.6f
    private const val CARPET_COST = 0.25f
    private const val CARPET_DOUBT = 0.006f
    private const val PORTAL_DOUBT = 0.4f
    private const val UNKNOWN = 9f
}
