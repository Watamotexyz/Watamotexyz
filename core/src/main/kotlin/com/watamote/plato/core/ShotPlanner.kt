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
    /** Strength to play, in percent: more than just enough to get to a hole. */
    val percent: Float,
    /** Chance that a normally steady hand gets this result. */
    val chance: Float,
    /** First leg of [shot] that relies on a guess (arrow carpet), or -1. */
    val uncertainFrom: Int,
    /** Portal where the ball should come out, for [Ending.PORTAL]. */
    val exit: Pt?,
    /** The shot expected after this one. */
    val next: List<Pt>
)

/** A shot that sent the ball into the water: it came back to where it was. */
class Failure(val angle: Float, val percent: Float)

/**
 * Picks the shot that leaves the fewest strokes to play, counting on a human aim: every shot is
 * judged together with its slightly missed versions.
 *
 * All speeds are told as the strength of the shot that starts with them, in percent. Each ground slows
 * the ball down in its own way. Rebounds are perfect mirrors, as measured on real shots. Arrow carpets
 * are treadmills: they move the ball along while it rolls over them, and carry it off when it stops
 * there. Where a portal comes out is a guess.
 */
object ShotPlanner {
    /** @param failures shots already tried from here: something about them is not as expected */
    fun plan(scene: Scene, power: PowerModel = PowerModel(), failures: List<Failure> = emptyList()): Plan? {
        val ball = scene.ball ?: return null
        if (scene.holes.isEmpty()) return null
        val course = Course(scene, ball, Pace(power, scene), power.belt, power.beltDoubt)
        course.study()
        val first = course.best(ball, FINE, failures) ?: return null
        val after = first.landing?.let { course.best(it, COARSE) }
        return Plan(
            shot = first.points, ending = first.ending, bounces = first.bounces, percent = first.percent,
            chance = first.chance, uncertainFrom = first.uncertainFrom,
            exit = if (first.ending == Ending.PORTAL) first.landing else null,
            next = after?.points.orEmpty()
        )
    }

    /**
     * @param rolled distance rolled at each point
     * @param changes distances rolled at each rebound and at each new ground, from the start on
     * @param grounds the new ground at each of [changes], or null for a rebound
     * @param hole what the way leads to in the end, if it is a hole
     * @param length how long the way is
     */
    class Trail(
        val rolled: FloatArray, val changes: FloatArray, val grounds: List<Ground?>, val hole: Pt?, val length: Float
    )

    /**
     * Places the points where the ball was seen on the path of a shot aimed at about [angle]. Stops
     * at the first point that walls alone do not explain, or at an arrow carpet.
     */
    fun trail(scene: Scene, angle: Float, points: List<Pt>, power: PowerModel = PowerModel()): Trail? {
        val ball = scene.ball ?: return null
        val course = Course(scene, ball, Pace(power, scene))
        val path = Path()
        var best: Trail? = null
        var bestScore = 0f
        for (i in -16..16) {
            course.roll(ball.x, ball.y, angle + i * 0.25f * DEGREE, 12, path, until = 4000f)
            val end = if (path.carpetAt >= 0f) path.carpetAt else path.length
            val rolled = ArrayList<Float>()
            var away = 0f
            for (p in points) {
                val from = rolled.lastOrNull() ?: 0f
                var at = 0f
                var miss = Float.MAX_VALUE
                path.project(p, from - 1.5f) { s, distance ->
                    // Far ahead on the path is less likely than right here.
                    val value = distance + 0.01f * (s - from)
                    if (value < miss) {
                        miss = value
                        at = s
                    }
                }
                // Each rebound can shift the rest of the way a little.
                if (miss > 4f * (1 + path.turns[path.legAt(at)]) || at > end) break
                rolled.add(maxOf(at, from))
                away += miss
            }
            if (rolled.isEmpty()) continue
            val score = rolled.size - 0.5f * away / rolled.size - 0.02f * abs(i)
            if (score > bestScore) {
                bestScore = score
                best = Trail(
                    rolled.toFloatArray(), path.at.copyOf(path.legs),
                    (0 until path.legs).map { if (path.isRebound(it)) null else Ground.values()[path.grounds[it].toInt()] },
                    if (path.end == End.HOLE && path.carpetAt < 0f) scene.holes[path.target] else null, path.length
                )
            }
        }
        return best
    }

    /** Speed of the carpets, as in [PowerModel.belt], that explains where a shot over them ended. */
    fun belt(scene: Scene, angle: Float, percent: Float, rest: Pt, power: PowerModel): Float? {
        val ball = scene.ball ?: return null
        val path = Path()
        val course = Course(scene, ball, Pace(power, scene))
        var best = 14f
        var found: Float? = null
        for (belt in floatArrayOf(1.4f, 2f, 3f, 4.5f, 7f, 10.5f, 16f, 24f, 35f)) {
            course.play(ball.x, ball.y, angle, percent, path, belt)
            if (path.carpetAt < 0f || path.end != End.SPENT) continue
            val miss = hypot(path.x[path.legs] - rest.x, path.y[path.legs] - rest.y)
            if (miss < best) {
                best = miss
                found = belt
            }
        }
        return found
    }

    /** What a [PowerModel] says about the grounds of a course, as tables: the planner asks millions of times. */
    private class Pace(power: PowerModel, scene: Scene) {
        private class Table(power: PowerModel, ground: Ground) {
            /** Distance rolled from every speed, by half percents. */
            val distances = FloatArray(201) { if (it == 0) 0f else power.reach(ground, it / 2f) }
            /** The speed that is enough for every distance, by pixels. */
            val speeds = FloatArray(distances[200].toInt() + 2)

            init {
                var i = 0
                for (d in speeds.indices) {
                    while (i < 199 && distances[i + 1] < d) i++
                    val span = (distances[i + 1] - distances[i]).coerceAtLeast(1e-3f)
                    speeds[d] = (i + ((d - distances[i]) / span).coerceIn(0f, 1f)) / 2f
                }
            }
        }

        private val tables = arrayOfNulls<Table>(Ground.values().size)
        /** How much less is known about each ground than about the one under the ball. */
        private val strange = FloatArray(tables.size)
        private val doubts: FloatArray
        val rebound = power.rebound
        /** How far a ball can go at all. */
        val longest: Float

        init {
            val own = scene.ball?.let { scene.groundAt(it) } ?: Ground.OTHER
            val present = BooleanArray(tables.size)
            for (ground in scene.grounds) present[ground.toInt()] = true
            present[own.ordinal] = true
            doubts = FloatArray(101) { power.doubt(own, it.coerceAtLeast(1).toFloat()) }
            for (ground in Ground.values()) if (present[ground.ordinal]) {
                tables[ground.ordinal] = Table(power, ground)
                strange[ground.ordinal] = (power.modelDoubt(ground) - power.modelDoubt(own)).coerceAtLeast(0f)
            }
            longest = tables.maxOf { it?.distances?.last() ?: 0f }
        }

        /** The speed of a ball that can still roll [distance]. */
        fun speed(ground: Byte, distance: Float): Float {
            val speeds = tables[ground.toInt()]!!.speeds
            val i = distance.toInt().coerceIn(0, speeds.size - 2)
            return speeds[i] + (speeds[i + 1] - speeds[i]) * (distance - i).coerceIn(0f, 1f)
        }

        /** How far a ball rolls at that speed if the ground stays the same. */
        fun distance(ground: Byte, speed: Float): Float {
            val distances = tables[ground.toInt()]!!.distances
            val i = (speed * 2).toInt().coerceIn(0, 199)
            return distances[i] + (distances[i + 1] - distances[i]) * (speed * 2 - i).coerceIn(0f, 1f)
        }

        fun doubt(percent: Float) = doubts[percent.toInt().coerceIn(1, 100)]

        fun strange(ground: Byte) = strange[ground.toInt()]

        private val misses = FloatArray(102) { power.missesHole(it.toFloat()) }

        /** Chance that a ball goes over a hole at that speed without falling in. */
        fun missesHole(speed: Float): Float {
            val i = speed.toInt().coerceIn(0, 100)
            return misses[i] + (misses[i + 1] - misses[i]) * (speed - i).coerceIn(0f, 1f)
        }
    }

    private class Candidate(
        val points: List<Pt>,
        val ending: Ending,
        val bounces: Int,
        val percent: Float,
        val chance: Float,
        val uncertainFrom: Int,
        /** Where the next shot is played from; null once in the hole. */
        val landing: Pt?
    )

    private enum class End { HOLE, PORTAL, SOFT, WATER, SPENT }

    /** One rolled path, reused to avoid allocations. A new leg starts at every rebound, and on every new ground. */
    private class Path {
        var x = FloatArray(8)
        var y = FloatArray(8)
        var at = FloatArray(8)
        /** What each leg is on, by the number of the [Ground], and how many rebounds there were before it. */
        var grounds = ByteArray(8)
        var turns = IntArray(8)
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
        /** Speed of the ball when it got to the end. */
        var speed = 0f
        /** Distance rolled on grounds that are less known, counted as much as they are. */
        var strange = 0f
        /** What [Course.after] adds for small errors that add up on the way. */
        var fuss = 0f
        val length get() = at[legs]

        fun start(px: Float, py: Float, ground: Byte) {
            x[0] = px
            y[0] = py
            at[0] = 0f
            grounds[0] = ground
            turns[0] = 0
            legs = 0
            bounces = 0
            target = -1
            carpetAt = -1f
            carpetLength = 0f
            carried = 0f
            cornerAt = -1f
            speed = 0f
            strange = 0f
        }

        /** Ends a leg; the next one has [ground] under it, after as many rebounds as [bounces]. */
        fun add(px: Float, py: Float, distance: Float, ground: Byte = grounds[legs]) {
            legs++
            if (legs == x.size) {
                x = x.copyOf(legs * 2)
                y = y.copyOf(legs * 2)
                at = at.copyOf(legs * 2)
                grounds = grounds.copyOf(legs * 2)
                turns = turns.copyOf(legs * 2)
            }
            x[legs] = px
            y[legs] = py
            at[legs] = distance
            grounds[legs] = ground
            turns[legs] = bounces
        }

        /** Whether a leg starts with a rebound; otherwise it starts with a new ground, or with the shot. */
        fun isRebound(leg: Int) = leg > 0 && turns[leg] != turns[leg - 1]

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

        /** The closest point of each leg to [p], from the distance [from] on. */
        inline fun project(p: Pt, from: Float, visit: (s: Float, distance: Float) -> Unit) {
            for (leg in 0 until legs) {
                val span = at[leg + 1] - at[leg]
                if (at[leg + 1] < from || span <= 0f) continue
                val dx = (x[leg + 1] - x[leg]) / span
                val dy = (y[leg + 1] - y[leg]) / span
                val t = ((p.x - x[leg]) * dx + (p.y - y[leg]) * dy).coerceIn((from - at[leg]).coerceIn(0f, span), span)
                visit(at[leg] + t, hypot(x[leg] + dx * t - p.x, y[leg] + dy * t - p.y))
            }
        }

        inline fun walk(step: Float, until: Float, visit: (Float, Float, Float) -> Unit) {
            var s = step
            while (s <= until) {
                pointAt(s) { px, py -> visit(px, py, s) }
                s += step
            }
        }
    }

    /** @param belt see [PowerModel.belt] */
    private class Course(
        val scene: Scene, ball: Pt, val pace: Pace, val belt: Float = 0f, val beltDoubt: Float = 1f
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
                    solid[it] || soft[it] || scene.water[it] || isEdge(scene.carpets, it) || isEdge(scene.grounds, it) ||
                        holeAt[it].toInt() != 0 || portalAt[it].toInt() != 0
                }, w, h
            )
            room = ByteArray(w * h) { (event[it] * 0.316f - 1f).toInt().coerceIn(1, 100).toByte() }
            portalCost = FloatArray(scene.portals.size) { UNKNOWN }
        }

        /** Whether something else is next to a pixel. */
        private fun isEdge(zones: ByteArray, i: Int): Boolean {
            val zone = zones[i]
            return i % w == 0 || i % w == w - 1 || i < w || i >= w * (h - 1) ||
                zones[i - 1] != zone || zones[i + 1] != zone || zones[i - w] != zone || zones[i + w] != zone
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

        /** Straight lines and rebounds, as if carpets did not move and the ball did not slow down. */
        fun roll(
            fromX: Float, fromY: Float, angle: Float, maxBounces: Int, path: Path,
            skip: Float = 0f, until: Float = pace.longest
        ) {
            var x = fromX
            var y = fromY
            var dx = cos(angle)
            var dy = sin(angle)
            var length = 0f
            var bounces = 0
            var leaving = portalAt[index(x, y)].toInt() // the ball just came out of this one
            path.start(x, y, scene.grounds[index(x, y)])
            while (true) {
                val here = index(x, y)
                if (scene.grounds[here] != path.grounds[path.legs]) path.add(x, y, length, scene.grounds[here])
                val step = minOf(if (length < skip) 1f else room[here].toFloat(), until - length)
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

        /** A shot of [percent], with moving carpets and the speed lost on every ground and on walls. */
        fun play(fromX: Float, fromY: Float, angle: Float, percent: Float, path: Path, belt: Float = this.belt) {
            var x = fromX
            var y = fromY
            var dx = cos(angle)
            var dy = sin(angle)
            var ground = scene.grounds[index(x, y)]
            /** What is left to roll if the ground stays the same: that also tells the speed. */
            var rest = pace.distance(ground, percent)
            var length = 0f
            var drawn = 0f
            var guard = 0
            var leaving = portalAt[index(x, y)].toInt()
            path.start(x, y, ground)
            path.end = End.SPENT
            while (guard++ < 4000) {
                val here = index(x, y)
                if (scene.grounds[here] != ground) {
                    val speed = pace.speed(ground, rest)
                    ground = scene.grounds[here]
                    rest = pace.distance(ground, speed)
                }
                val zone = scene.carpets[here].toInt()
                val push = if (zone != 0) scene.pushes[zone - 1] else STILL
                val moving = push.x != 0f || push.y != 0f
                val rolls = rest >= 1.5f
                var stepX: Float
                var stepY: Float
                val left = rest
                if (!rolls) {
                    if (!moving) break
                    stepX = push.x
                    stepY = push.y
                    path.carried += 1f
                } else {
                    val step = minOf(if (zone != 0) 1.5f else room[here].toFloat(), rest)
                    val drift = if (moving) minOf(belt * step / pace.speed(ground, rest).coerceAtLeast(0.2f), 1.5f) else 0f
                    stepX = dx * step + push.x * drift
                    stepY = dy * step + push.y * drift
                    path.carried += drift
                    path.strange += step * pace.strange(ground)
                    rest -= step
                }
                if (solid[index(x + stepX, y + stepY)]) {
                    val face = face(x + stepX, y + stepY)
                    val n = face.n ?: break
                    val dot = dx * n.x + dy * n.y
                    if (rolls && dot < 0f) {
                        if (path.bounces >= MAX_BOUNCES) break
                        // Only this time: the step was not made.
                        rest = afterRebound(ground, left)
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
            path.speed = pace.speed(ground, rest)
            path.add(x, y, length)
        }

        /** What a ball that could still roll [rest] can roll once it bounced. */
        private fun afterRebound(ground: Byte, rest: Float) =
            if (pace.rebound > 0.99f) rest else pace.distance(ground, pace.rebound * pace.speed(ground, rest))

        /** How far along a [roll] a ball played at [percent] goes; sets the speed left at the end. */
        private fun travel(p: Path, percent: Float): Float {
            var ground = p.grounds[0]
            var rest = pace.distance(ground, percent)
            p.strange = 0f
            for (leg in 0 until p.legs) {
                if (p.isRebound(leg)) rest = afterRebound(ground, rest)
                if (p.grounds[leg] != ground) {
                    val speed = pace.speed(ground, rest)
                    ground = p.grounds[leg]
                    rest = pace.distance(ground, speed)
                }
                val span = p.at[leg + 1] - p.at[leg]
                p.strange += minOf(rest, span) * pace.strange(ground)
                if (rest < span) {
                    p.speed = 0f
                    return p.at[leg] + rest
                }
                rest -= span
            }
            p.speed = pace.speed(ground, rest)
            return p.length
        }

        /** From how far along a [roll] a ball can be sent back to its start. */
        private fun wayBack(p: Path): Float {
            var speed = 0f
            for (leg in 0 until p.legs) {
                if (p.isRebound(leg)) speed /= pace.rebound
                val ground = p.grounds[leg]
                val rest = pace.distance(ground, speed)
                val span = p.at[leg + 1] - p.at[leg]
                val range = pace.distance(ground, 100f)
                if (rest + span > range) return p.at[leg] + range - rest
                speed = pace.speed(ground, rest + span)
            }
            return p.length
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
            val rolls = if (radius > CAPTURE) 720 else 1440
            val parts = arrayOfNulls<FloatArray>(16)
            everywhere(parts.size) { part ->
                val path = Path()
                val found = FloatArray(strokes.size) { UNKNOWN }
                for (i in part until rolls step parts.size) {
                    roll(target.x, target.y, i * 2f * PI.toFloat() / rolls, 3, path, skip = radius + 1f)
                    path.walk(5f, wayBack(path)) { x, y, s ->
                        val carpet = if (path.carpetAt in 0f..s) minOf(path.carpetLength, s - path.carpetAt) else 0f
                        val value = 1f + cost + (1f - chance(s, path.turns[path.legAt(s)], carpet, radius)) * MISS
                        val c = cell(x, y)
                        if (value < found[c]) found[c] = value
                    }
                }
                parts[part] = found
            }
            for (found in parts) for (c in strokes.indices) strokes[c] = minOf(strokes[c], found!![c])
        }

        /** What the strokes left were when [playOn] last rolled from each cell. */
        private val tried = FloatArray(columns * rows) { UNKNOWN }

        /**
         * Improves cells from where one more stroke gives a better position. It rolls backwards from the
         * good positions, the best ones first, until nearly nothing can be gained any more.
         */
        private fun playOn() {
            val cells = strokes.indices.filter { isFree(centerX(it), centerY(it)) && !soft[index(centerX(it), centerY(it))] }
            val value = FloatArray(strokes.size) { UNKNOWN }
            for (c in cells) value[c] = ONE_MORE + worth(centerX(c), centerY(c))
            val sources = cells.filter { value[it] < tried[it] - 0.03f }.sortedBy { value[it] }
            for (batch in sources.chunked(BATCH)) {
                val least = value[batch[0]]
                if (cells.sumOf { (strokes[it] - least).coerceAtLeast(0f).toDouble() } < 0.02 * cells.size) break
                val parts = arrayOfNulls<FloatArray>(8)
                everywhere(parts.size) { part ->
                    val path = Path()
                    val found = FloatArray(strokes.size) { UNKNOWN }
                    for (k in part until batch.size step parts.size) {
                        val from = batch[k]
                        for (i in 0 until 40) {
                            // Not the same directions everywhere.
                            roll(centerX(from), centerY(from), (i + from % 7 / 7f) * 2f * PI.toFloat() / 40, 1, path)
                            path.walk(7f, wayBack(path)) { x, y, _ ->
                                val c = cell(x, y)
                                if (value[from] < found[c]) found[c] = value[from]
                            }
                        }
                    }
                    parts[part] = found
                }
                for (found in parts) for (c in cells) strokes[c] = minOf(strokes[c], found!![c])
                for (c in batch) tried[c] = value[c]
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

        fun best(from: Pt, angles: Int, failures: List<Failure> = emptyList()): Candidate? {
            val home = smooth[cell(from.x, from.y)].coerceAtMost(4f)
            val turn = 2f * PI.toFloat() / angles
            val percents = generateSequence(WEAKEST) { it * STRENGTH_STEP }.takeWhile { it < 100f }.toList() + 100f
            val levels = percents.size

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
                        val at = i * levels + k
                        val isGuess = meetsCarpet(straight, percents[k])
                        if (isGuess && i % 2 == 1 && guessed[k]) {
                            // Slow to play and only guessed anyway: the angle next to it will do.
                            left[at] = left[at - levels]
                            fuss[at] = fuss[at - levels]
                        } else {
                            guessed[k] = isGuess
                            left[at] = after(from, i * turn, percents[k], straight, belts, played, home)
                            fuss[at] = straight.fuss
                        }
                    }
                }
            }

            for (f in failures) for (i in 0 until angles) for (k in 0 until levels) {
                val off = abs(i * turn - f.angle) % (2 * PI.toFloat())
                val isAlike = minOf(off, 2 * PI.toFloat() - off) < 2.5f * DEGREE && abs(ln(percents[k] / f.percent)) < 0.12f
                if (isAlike) fuss[i * levels + k] += FAILURE_COST
            }

            // Then with an unsteady hand: neighbours in angle and strength count too.
            val steady = FloatArray(angles * levels)
            val strengthWeights = Array(levels) { bell(pace.doubt(percents[it]) / ln(STRENGTH_STEP)) }
            for (i in 0 until angles) for (k in 0 until levels) {
                var sum = 0f
                val spread = strengthWeights[k]
                for (j in spread.indices) {
                    val near = (k + j - spread.size / 2).coerceIn(0, levels - 1)
                    sum += spread[j] * left[i * levels + near]
                }
                steady[i * levels + k] = sum
            }
            val weights = bell(AIM_ERROR / turn)
            var best = -1
            var bestScore = Float.MAX_VALUE
            for (i in 0 until angles) for (k in 0 until levels) {
                val at = i * levels + k
                if (left[at] >= bestScore) continue
                var sum = fuss[at] + GENTLE * percents[k]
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
            val angle = best / levels * turn
            return candidate(from, angle, tuned(from, angle, percents[best % levels], belts, home), turn)
        }

        /** The best strength around [percent]: those compared so far are far apart. */
        private fun tuned(from: Pt, angle: Float, percent: Float, belts: FloatArray, home: Float): Float {
            // An unsteady hand, for the angle then for the strength.
            val turns = FloatArray(5) { (it - 2) * 0.8f }
            val changes = FloatArray(13) { (it - 6) * 0.4f }
            fun usual(z: Float) = exp(-z * z / 2)
            val ways = turns.map { z -> Path().also { roll(from.x, from.y, angle + z * AIM_ERROR, MAX_BOUNCES, it) } }
            val played = Path()
            var best = percent
            var bestScore = Float.MAX_VALUE
            for (step in -8..8) {
                val wanted = percent * exp(step * ln(STRENGTH_STEP) / 6)
                if (wanted > 100f) break
                val doubt = pace.doubt(wanted)
                var sum = 0f
                var total = 0f
                for ((i, way) in ways.withIndex()) for (change in changes) {
                    val weight = usual(turns[i]) * usual(change)
                    val strokes = after(from, angle + turns[i] * AIM_ERROR, wanted * exp(change * doubt), way, belts, played, home)
                    sum += weight * (strokes + way.fuss)
                    total += weight
                }
                val score = sum / total + GENTLE * wanted
                if (score < bestScore) {
                    bestScore = score
                    best = wanted
                }
            }
            return best
        }

        private fun meetsCarpet(way: Path, percent: Float) = way.carpetAt >= 0f && travel(way, percent) > way.carpetAt

        /**
         * Strokes left after a shot of [percent], played perfectly; sets the [Path.fuss] of [way].
         * @param way the [roll] in that direction
         * @param played used to follow the ball over carpets
         */
        private fun after(
            from: Pt, angle: Float, percent: Float, way: Path, belts: FloatArray, played: Path, home: Float
        ): Float {
            if (!meetsCarpet(way, percent)) {
                val went = travel(way, percent)
                way.fuss = fuss(way.turns[way.legAt(went)], way.cornerAt in 0f..went, 0f, way.strange)
                return outcome(way, went, false, home)
            }
            var strokes = 0f
            var fuss = 0f
            for (b in belts) {
                play(from.x, from.y, angle, percent, played, b)
                strokes += outcome(played, played.length, true, home)
                fuss += fuss(played.bounces, played.cornerAt >= 0f, played.carried, played.strange)
            }
            way.fuss = fuss / belts.size
            return strokes / belts.size
        }

        /** Every rebound adds up small errors, a corner a big one; carpets and new grounds are only guessed. */
        private fun fuss(bounces: Int, corner: Boolean, carried: Float, strange: Float) =
            0.12f * bounces + (if (corner) 0.4f else 0f) + minOf(0.01f * carried, 0.3f) + minOf(0.015f * strange, 0.25f)

        /** Gaussian weights with their middle at the center, adding up to 1. */
        private fun bell(sigma: Float): FloatArray {
            val half = (2.5f * sigma).toInt().coerceAtLeast(1)
            val w = FloatArray(2 * half + 1) { exp(-((it - half) / sigma.coerceAtLeast(0.3f)).let { z -> z * z } / 2f) }
            val total = w.sum()
            return FloatArray(w.size) { w[it] / total }
        }

        /**
         * Strokes left for a ball that went as far as [went] along [p].
         * @param complete [p] was played to the end; otherwise it only shows the way
         */
        private fun outcome(p: Path, went: Float, complete: Boolean, home: Float): Float {
            if (went < p.length) return p.pointAt(went) { x, y -> worth(x, y) }
            return when (p.end) {
                End.HOLE -> pace.missesHole(p.speed)
                // It may come out with the speed it had, who knows where to.
                End.PORTAL -> portalCost[p.target] + 0.004f * p.speed
                End.SOFT -> SOFT_COST + p.pointAt(p.length) { x, y -> worth(x, y) }
                End.WATER -> home + 1.5f
                End.SPENT ->
                    // Rebounds were cut short: past that point nothing is known.
                    if (!complete && p.speed > 1f) home + 0.5f
                    else p.pointAt(p.length) { x, y -> worth(x, y) }
            }
        }

        private fun candidate(from: Pt, angle: Float, percent: Float, turn: Float): Candidate {
            val p = Path()
            play(from.x, from.y, angle, percent, p)
            val end = p.end
            val target = p.target
            val rebounds = p.bounces
            var aim = angle
            var chance = 1f
            if (end == End.HOLE || end == End.PORTAL) {
                // Aim at the middle of the angles that work, not at the first one found.
                val fine = 0.1f * DEGREE
                fun works(i: Int): Boolean {
                    play(from.x, from.y, angle + i * fine, percent, p)
                    return p.end == end && p.target == target && p.bounces == rebounds
                }
                var low = 0
                var high = 0
                while (low > -100 && works(low - 1)) low--
                while (high < 100 && works(high + 1)) high++
                aim = angle + (low + high) / 2f * fine
                chance = chance((high - low) / 2f * fine, rebounds)
                play(from.x, from.y, aim, percent, p)
                if (p.end != end) play(from.x, from.y, angle, percent, p)
            }

            val points = (0..p.legs).map { Pt(p.x[it], p.y[it]) }.toMutableList()
            val uncertain = if (p.carpetAt >= 0f) p.legAt(p.carpetAt) else -1
            return when (p.end) {
                End.HOLE -> {
                    points[points.size - 1] = scene.holes[p.target]
                    Candidate(points, Ending.HOLE, p.bounces, percent, chance, uncertain, null)
                }
                End.PORTAL -> {
                    points[points.size - 1] = scene.portals[p.target]
                    Candidate(points, Ending.PORTAL, p.bounces, percent, chance, uncertain, scene.portals[exits[p.target]])
                }
                else -> Candidate(points, Ending.STOP, p.bounces, percent, chance, uncertain, points.last())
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
    /** Strengths compared at first, in percent, and how much stronger each is than the one before. */
    private const val WEAKEST = 4f
    private const val STRENGTH_STEP = 1.07f
    /** Between two equal shots, the weaker one: strokes for each percent. */
    private const val GENTLE = 0.0013f
    private val STILL = Pt(0f, 0f)
    private const val CELL = 10
    private const val NORMAL_RADIUS = 5
    private const val CAPTURE = 6.5f // the ball drops when its center comes this close
    private const val PORTAL_CAPTURE = 10f
    private const val AIM_ERROR = 0.02f // radians, a finger on a phone
    private const val BOUNCE_ERROR = 3f
    private const val MISS = 1.3f // extra strokes after a failed attempt
    private const val SOFT_COST = 0.6f
    private const val FAILURE_COST = 0.5f
    private const val CARPET_COST = 0.25f
    private const val CARPET_DOUBT = 0.006f
    private const val PORTAL_DOUBT = 0.4f
    private const val UNKNOWN = 9f
    /** A stroke that only brings the ball to a better place. */
    private const val ONE_MORE = 1.12f
    /** Cells to roll from before looking again at what is left to do. */
    private const val BATCH = 48
}
