package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

class Plan(
    /** Ball path for the recommended shot: ball, bounce points, stop point. */
    val shot: List<Pt>,
    val sinks: Boolean,
    val bounces: Int,
    /** Width of the angle window that still sinks; 0 when the shot does not sink. */
    val toleranceDeg: Float,
    /** Suggested way from the stop point to the hole, for the next shots. */
    val route: List<Pt>,
    /** First segment of [shot] that crosses an arrow zone (not simulated), or -1. */
    val uncertainFrom: Int
)

/**
 * Tries 720 shot angles with wall rebounds and keeps the one that sinks with the widest margin,
 * or else the one that stops closest to the hole by walking distance around the walls.
 */
object ShotPlanner {
    private const val ANGLES = 720
    private const val MAX_BOUNCES = 3
    private const val CAPTURE = 6f
    private const val MIN_SINK_STEPS = 3 // 1.5 degrees
    private const val SINK_SCORE = -200f
    private const val NORMAL_RADIUS = 6
    private const val UNREACHED = Int.MAX_VALUE

    fun plan(scene: Scene): Plan? {
        val ball = scene.ball ?: return null
        if (scene.holes.isEmpty()) return null
        var radius = scene.ballRadius.roundToInt()
        var course = Course(scene, ball, radius)
        // A passage narrower than the estimate would make the hole unreachable: retry thinner.
        while (course.distanceAt(ball.x, ball.y) == UNREACHED && radius > 2) {
            radius -= 2
            course = Course(scene, ball, radius)
        }
        return course.solve()
    }

    private class Shot(
        val points: List<Pt>,
        val sinks: Boolean,
        val bounces: Int,
        val score: Float,
        val uncertainFrom: Int
    )

    private class Course(val scene: Scene, val ball: Pt, radius: Int) {
        val w = scene.width
        val h = scene.height
        val blocked: BooleanArray
        val dist: IntArray
        val holeInSight: BooleanArray
        val maxLength = (hypot(scene.arena.width.toFloat(), scene.arena.height.toFloat()) * 1.6f).toInt()

        init {
            val arena = scene.arena
            val solid = BooleanArray(w * h) {
                val x = it % w
                val y = it / w
                scene.walls[it] || scene.obstacles[it] ||
                    x <= arena.minX || x >= arena.maxX || y <= arena.minY || y >= arena.maxY
            }
            blocked = Grid.dilate(solid, w, h, radius)
            carve(ball, radius)
            scene.holes.forEach { carve(it, radius + 3) }
            dist = walkingDistances()
            holeInSight = visibleFromHoles()
        }

        private fun carve(p: Pt, r: Int) {
            for (y in p.y.toInt() - r..p.y.toInt() + r) for (x in p.x.toInt() - r..p.x.toInt() + r) {
                val dx = x - p.x
                val dy = y - p.y
                if (x in 0 until w && y in 0 until h && dx * dx + dy * dy <= r * r && !scene.walls[y * w + x]) {
                    blocked[y * w + x] = false
                }
            }
        }

        fun isBlocked(x: Float, y: Float): Boolean {
            val xi = x.toInt()
            val yi = y.toInt()
            return x < 0f || y < 0f || xi >= w || yi >= h || blocked[yi * w + xi]
        }

        private fun cell(p: Pt) = p.y.toInt().coerceIn(0, h - 1) * w + p.x.toInt().coerceIn(0, w - 1)

        fun distanceAt(x: Float, y: Float) = dist[cell(Pt(x, y))]

        /** Dijkstra from all holes over free ground, with step costs 10 (straight) and 14 (diagonal). */
        private fun walkingDistances(): IntArray {
            val d = IntArray(w * h) { UNREACHED }
            val buckets = Array(15) { IntQueue() }
            var pending = 0
            fun push(i: Int, value: Int) {
                d[i] = value
                buckets[value % buckets.size].add(i)
                pending++
            }
            scene.holes.forEach { push(cell(it), 0) }
            var level = 0
            while (pending > 0) {
                val bucket = buckets[level % buckets.size]
                while (!bucket.isEmpty) {
                    val i = bucket.poll()
                    pending--
                    if (d[i] != level) continue
                    val x = i % w
                    val y = i / w
                    for (dy in -1..1) for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until w || ny !in 0 until h) continue
                        val j = ny * w + nx
                        if (blocked[j] || scene.water[j]) continue
                        val next = level + if (dx != 0 && dy != 0) 14 else 10
                        if (next < d[j]) push(j, next)
                    }
                }
                level++
            }
            return d
        }

        private fun visibleFromHoles(): BooleanArray {
            val seen = BooleanArray(w * h)
            for (hole in scene.holes) {
                for (i in 0 until ANGLES) {
                    val a = i / ANGLES.toFloat() * 2f * PI.toFloat()
                    val dx = cos(a)
                    val dy = sin(a)
                    var x = hole.x
                    var y = hole.y
                    while (!isBlocked(x, y) && !scene.water[cell(Pt(x, y))]) {
                        seen[cell(Pt(x, y))] = true
                        x += dx
                        y += dy
                    }
                }
            }
            return seen
        }

        /** Surface normal at a blocked point, from where the free ground lies around it. */
        private fun normal(x: Float, y: Float): Pt? {
            var nx = 0f
            var ny = 0f
            for (dy in -NORMAL_RADIUS..NORMAL_RADIUS) for (dx in -NORMAL_RADIUS..NORMAL_RADIUS) {
                if (dx * dx + dy * dy > NORMAL_RADIUS * NORMAL_RADIUS) continue
                if (isBlocked(x.toInt() + dx + 0.5f, y.toInt() + dy + 0.5f)) {
                    nx -= dx
                    ny -= dy
                }
            }
            val len = hypot(nx, ny)
            return if (len > 1e-3f) Pt(nx / len, ny / len) else null
        }

        private fun shoot(angle: Float): Shot? {
            var x = ball.x
            var y = ball.y
            var dx = cos(angle)
            var dy = sin(angle)
            var length = 0
            var bounces = 0
            var arrowLength = 0
            var uncertainFrom = -1
            val points = arrayListOf(ball)
            var best: Shot? = null
            while (length < maxLength) {
                val nx = x + dx
                val ny = y + dy
                if (isBlocked(nx, ny)) {
                    if (bounces >= MAX_BOUNCES) break
                    val n = normal(nx, ny) ?: break
                    val dot = dx * n.x + dy * n.y
                    if (dot >= 0f) break
                    dx -= 2f * dot * n.x
                    dy -= 2f * dot * n.y
                    bounces++
                    points.add(Pt(x, y))
                    if (isBlocked(x + dx, y + dy)) break
                    continue
                }
                x = nx
                y = ny
                length++
                scene.holes.firstOrNull { (x - it.x) * (x - it.x) + (y - it.y) * (y - it.y) <= CAPTURE * CAPTURE }
                    ?.let { return Shot(points + it, true, bounces, SINK_SCORE, uncertainFrom) }
                val i = cell(Pt(x, y))
                if (scene.water[i]) break
                if (scene.arrows[i]) {
                    arrowLength++
                    if (uncertainFrom < 0) uncertainFrom = points.size - 1
                }
                if (length >= 12 && length % 3 == 0) {
                    val walk = if (dist[i] != UNREACHED) dist[i] / 10f
                    else 2000f + scene.holes.minOf { hypot(x - it.x, y - it.y) }
                    val score = walk + 0.08f * length + 14f * bounces + 0.5f * arrowLength -
                        (if (holeInSight[i]) 60f else 0f)
                    if (best == null || score < best.score) {
                        best = Shot(points + Pt(x, y), false, bounces, score, uncertainFrom)
                    }
                }
            }
            return best
        }

        fun solve(): Plan? {
            val shots = arrayOfNulls<Shot>(ANGLES)
            for (i in 0 until ANGLES) shots[i] = shoot(i / ANGLES.toFloat() * 2f * PI.toFloat())

            // Group neighbouring sinking angles: a wide group forgives an imprecise aim.
            val groups = ArrayList<MutableList<Int>>()
            for (i in 0 until ANGLES) {
                val s = shots[i]?.takeIf { it.sinks } ?: continue
                val last = groups.lastOrNull()
                if (last != null && last.last() == i - 1 && shots[i - 1]!!.bounces == s.bounces) last.add(i)
                else groups.add(mutableListOf(i))
            }
            // A window thinner than a finger can aim is a gamble, not a recommendation.
            val window = groups.filter { it.size >= MIN_SINK_STEPS }
                .maxByOrNull { it.size / (1f + 0.6f * shots[it[it.size / 2]]!!.bounces) }
            val chosen = if (window != null) {
                shots[window[window.size / 2]]!!
            } else {
                // Judge each angle with its neighbours so that the pick survives a small aiming error.
                val best = (0 until ANGLES).filter { shots[it] != null }.minByOrNull { i ->
                    (-2..2).sumOf { k -> (shots[(i + k + ANGLES) % ANGLES]?.score ?: 5000f).toDouble() }
                } ?: return null
                shots[best]!!
            }
            return Plan(
                shot = chosen.points,
                sinks = chosen.sinks,
                bounces = chosen.bounces,
                toleranceDeg = (window?.size ?: 0) * 360f / ANGLES,
                route = if (chosen.sinks) emptyList() else route(chosen.points.last()),
                uncertainFrom = chosen.uncertainFrom
            )
        }

        private fun clearLine(a: Pt, b: Pt): Boolean {
            val steps = hypot(b.x - a.x, b.y - a.y).toInt() + 1
            return (0..steps).none {
                val t = it.toFloat() / steps
                isBlocked(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
            }
        }

        /** Walks down the distance field and straightens the result. */
        private fun route(start: Pt): List<Pt> {
            var i = cell(start)
            if (dist[i] == UNREACHED) return emptyList()
            val path = arrayListOf(start)
            var anchor = start
            var previous = start
            while (dist[i] > 0) {
                val x = i % w
                val y = i / w
                var next = i
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx in 0 until w && ny in 0 until h && dist[ny * w + nx] < dist[next]) next = ny * w + nx
                }
                if (next == i) break
                i = next
                val p = Pt(i % w + 0.5f, i / w + 0.5f)
                if (!clearLine(anchor, p) && previous != anchor) {
                    path.add(previous)
                    anchor = previous
                }
                previous = p
            }
            path.add(scene.holes.minByOrNull { hypot(previous.x - it.x, previous.y - it.y) }!!)
            return path
        }
    }

    private class IntQueue {
        private var data = IntArray(64)
        private var head = 0
        private var tail = 0
        val isEmpty get() = head == tail
        fun add(v: Int) {
            if (tail == data.size) {
                if (head > 0) {
                    data.copyInto(data, 0, head, tail)
                    tail -= head
                    head = 0
                } else {
                    data = data.copyOf(data.size * 2)
                }
            }
            data[tail++] = v
        }
        fun poll(): Int = data[head++]
    }
}
