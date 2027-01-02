package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The billiards table of Plato, in units of its own: pixels of a screen 720 wide, counted from the
 * corner where the left and the top cushions would meet. Plato always draws the same one.
 */
object PoolTable {
    const val WIDTH = 443f
    const val HEIGHT = 884.5f
    const val RADIUS = 13.13f
    /** The cue ball breaks from below this line. */
    const val HEAD_LINE = 663.4f
    const val BALLS = 16

    /** Top left, top right, middle left, middle right, bottom left, bottom right. */
    val pockets: List<Pocket> = listOf(
        Pocket(-4f, -4f, 24f), Pocket(WIDTH + 4f, -4f, 24f),
        Pocket(-17.5f, HEIGHT / 2, 20f), Pocket(WIDTH + 17.5f, HEIGHT / 2, 20f),
        Pocket(-4f, HEIGHT + 4f, 24f), Pocket(WIDTH + 4f, HEIGHT + 4f, 24f)
    )

    /** Cushions, then the sides of the pockets: x and y of both ends, four numbers for each one. */
    internal val edges: FloatArray
    /** For each of [edges], the direction in which a ball leaves it. */
    internal val normals: FloatArray
    /** Where two edges meet, two numbers for each corner. */
    internal val corners: FloatArray

    /** How far from the corner of the table the cushion starts, and from the middle of the table. */
    private const val CORNER = 36f
    private const val SIDE = 27.9f
    /** The sides of a pocket end there. */
    private const val DEPTH = 9.7f

    init {
        val lines = ArrayList<FloatArray>()
        // The left half of the top, and the upper half of the left side; the others are mirrored.
        val quarter = listOf(
            floatArrayOf(CORNER, 0f, WIDTH / 2, 0f), floatArrayOf(CORNER, 0f, CORNER - DEPTH, -DEPTH),
            floatArrayOf(0f, CORNER, 0f, HEIGHT / 2 - SIDE), floatArrayOf(0f, CORNER, -DEPTH, CORNER - DEPTH),
            floatArrayOf(0f, HEIGHT / 2 - SIDE, -DEPTH, HEIGHT / 2 - SIDE + 2.2f)
        )
        for (right in listOf(false, true)) for (low in listOf(false, true)) for (q in quarter) lines.add(
            FloatArray(4) { i ->
                if (i % 2 == 0) (if (right) WIDTH - q[i] else q[i]) else if (low) HEIGHT - q[i] else q[i]
            }
        )
        edges = FloatArray(lines.size * 4) { lines[it / 4][it % 4] }
        normals = FloatArray(lines.size * 2)
        for (i in lines.indices) {
            val (ax, ay, bx, by) = lines[i]
            val length = hypot(bx - ax, by - ay)
            var nx = (by - ay) / length
            var ny = (ax - bx) / length
            // A ball is always on the side of the pocket's middle, or of the table's for a cushion.
            val isSide = !isCushion(i)
            val p = pockets.minBy { hypot(it.x - bx, it.y - by) }
            val toX = if (isSide) p.x - ax else WIDTH / 2 - ax
            val toY = if (isSide) p.y - ay else HEIGHT / 2 - ay
            if (nx * toX + ny * toY < 0) {
                nx = -nx
                ny = -ny
            }
            normals[2 * i] = nx
            normals[2 * i + 1] = ny
        }
        corners = lines.filterIndexed { i, _ -> !isCushion(i) }
            .flatMap { listOf(it[0], it[1], it[2], it[3]) }.toFloatArray()
    }

    /** Whether this one of the [edges] is a cushion, and not the side of a pocket. */
    internal fun isCushion(edge: Int) = edge % 5 == 0 || edge % 5 == 2

    /** Whether a ball can lie there. */
    fun isInside(x: Float, y: Float) = x >= RADIUS && y >= RADIUS && x <= WIDTH - RADIUS && y <= HEIGHT - RADIUS
}

/** @param fall a ball falls when its middle gets that close */
class Pocket(val x: Float, val y: Float, val fall: Float)

/** Balls lying still. The cue ball has the number 0. */
class PoolBalls(val x: FloatArray = FloatArray(PoolTable.BALLS), val y: FloatArray = FloatArray(PoolTable.BALLS), var present: Int = 0) {
    operator fun contains(ball: Int) = present shr ball and 1 != 0

    fun put(ball: Int, atX: Float, atY: Float) {
        x[ball] = atX
        y[ball] = atY
        present = present or (1 shl ball)
    }

    fun copy() = PoolBalls(x.copyOf(), y.copyOf(), present)

    /** Whether a ball fits there, without touching another one than [except]. */
    fun isFree(atX: Float, atY: Float, except: Int = -1, margin: Float = 1f): Boolean {
        if (!PoolTable.isInside(atX, atY)) return false
        for (b in 0 until PoolTable.BALLS) {
            if (b != except && b in this && hypot(x[b] - atX, y[b] - atY) < 2 * PoolTable.RADIUS + margin) return false
        }
        return true
    }
}

/**
 * How the balls of Plato move, as far as we know.
 * @param reach how far the cue ball would roll without meeting anything, with all the power
 * @param cushion the part of its speed that a ball keeps when it comes straight back from a cushion
 * @param bounce the same for two balls
 * @param follow how much of its rolling the cue ball keeps when it hits another one: 0 when it
 * leaves along the line that Plato draws, 1 when it bends forward like on a real table
 * @param curve 1 when half the power gives half the speed, more when it gives less
 */
data class PoolPhysics(
    val reach: Float = 5000f, val cushion: Float = 0.78f, val bounce: Float = 0.95f, val follow: Float = 0.3f, val curve: Float = 1f
) {
    /** The speed given by a power from 0 to 1. */
    fun speed(power: Float) = power.pow(curve) * sqrt(reach)

    /** The power for a ball to roll that far. */
    fun power(distance: Float) = sqrt(distance / reach).pow(1 / curve)
}

/** What a shot does. It is used again for the next one. */
class PoolShot {
    /** The first ball that the cue ball touches, or -1. */
    var first = -1
    /** Balls in pockets, in order; the cue ball too. */
    val potted = IntArray(PoolTable.BALLS)
    var pots = 0
    /** The pocket of each ball. */
    val pocket = IntArray(PoolTable.BALLS)
    /** Cushions that each ball touched, and how many before the cue ball touched a ball. */
    val cushions = IntArray(PoolTable.BALLS)
    var kicks = 0
    /** Balls that the cue ball touched, as bits; for each ball, those that touched it. */
    val touched = IntArray(PoolTable.BALLS)
    /** Where the balls are in the end. */
    var balls = PoolBalls()
    /** Where the cue ball touched the first one. */
    var hitX = 0f
    var hitY = 0f
    /** The speed of the first ball touched, as the distance it could roll. */
    var push = 0f
    /** Where the balls turned, when asked for. */
    var paths: Array<ArrayList<Pt>>? = null

    val scratch get() = 0 !in balls

    fun isPotted(ball: Int): Boolean {
        for (i in 0 until pots) if (potted[i] == ball) return true
        return false
    }
}

/**
 * Plays shots. Distances are in units of [PoolTable]; a unit of time is such that a ball rolling at
 * the speed v stops after v². Not for several threads at once.
 */
class PoolSimulator {
    private val n = PoolTable.BALLS
    private val x = FloatArray(n)
    private val y = FloatArray(n)
    private val vx = FloatArray(n)
    private val vy = FloatArray(n)
    /** The speed at which the surface of the ball turns. Slower or faster than the ball, it slides. */
    private val wx = FloatArray(n)
    private val wy = FloatArray(n)
    /** Mean speed during the current step. */
    private val sx = FloatArray(n)
    private val sy = FloatArray(n)
    private val moving = IntArray(n)
    private var present = 0

    /**
     * @param angle in radians, 0 to the right, growing clockwise on the screen
     * @param power from 0 to 1, as the power bar shows it
     */
    fun play(from: PoolBalls, angle: Float, power: Float, physics: PoolPhysics, out: PoolShot): PoolShot {
        from.x.copyInto(x)
        from.y.copyInto(y)
        present = from.present
        vx.fill(0f)
        vy.fill(0f)
        wx.fill(0f)
        wy.fill(0f)
        out.first = -1
        out.pots = 0
        out.kicks = 0
        out.push = 0f
        out.cushions.fill(0)
        out.touched.fill(0)
        out.paths?.forEachIndexed { b, path ->
            path.clear()
            if (b in from) path.add(Pt(x[b], y[b]))
        }
        val speed = physics.speed(power)
        vx[0] = speed * cos(angle)
        vy[0] = speed * sin(angle)
        wx[0] = vx[0]
        wy[0] = vy[0]
        var steps = 0
        while (steps++ < MOST_STEPS && step(physics, out)) Unit
        x.copyInto(out.balls.x)
        y.copyInto(out.balls.y)
        out.balls.present = present
        out.paths?.forEachIndexed { b, path -> if (present shr b and 1 != 0 && path.isNotEmpty()) path.add(Pt(x[b], y[b])) }
        return out
    }

    /** Moves everything up to the next contact, or a little. */
    private fun step(physics: PoolPhysics, out: PoolShot): Boolean {
        var count = 0
        var fastest = 0f
        var longest = Float.MAX_VALUE
        for (b in 0 until n) {
            if (present shr b and 1 == 0) continue
            val v = hypot(vx[b], vy[b])
            val slip = hypot(vx[b] - wx[b], vy[b] - wy[b])
            if (v < SLOWEST && slip < SLOWEST) {
                vx[b] = 0f
                vy[b] = 0f
                wx[b] = 0f
                wy[b] = 0f
                sx[b] = 0f
                sy[b] = 0f
                continue
            }
            moving[count++] = b
            fastest = maxOf(fastest, v)
            if (slip > SLIPPING) longest = minOf(longest, maxOf(slip / (3.5f * SLIDE) / 3, 0.5f))
        }
        if (count == 0) return false
        val dt = minOf(longest, maxOf(2 * SLOW_DOWN * fastest, 1f))

        for (k in 0 until count) {
            val b = moving[k]
            slow(b, dt)
        }
        // The first thing that happens in this step.
        var first = dt
        var ball = -1
        var other = -1
        var edge = -1
        var corner = -1
        var pocket = -1
        for (k in 0 until count) {
            val b = moving[k]
            val speed2 = sx[b] * sx[b] + sy[b] * sy[b]
            if (speed2 == 0f) continue
            for (c in 0 until n) {
                if (c == b || present shr c and 1 == 0) continue
                val t = meet(x[c] - x[b], y[c] - y[b], sx[b] - sx[c], sy[b] - sy[c], 2 * PoolTable.RADIUS)
                if (t < first) {
                    first = t
                    ball = b
                    other = c
                    edge = -1
                    corner = -1
                    pocket = -1
                }
            }
            val endX = x[b] + sx[b] * first
            val endY = y[b] + sy[b] * first
            if (PoolTable.isInside(x[b], y[b]) && PoolTable.isInside(endX, endY)) continue
            for (p in PoolTable.pockets.indices) {
                val at = PoolTable.pockets[p]
                val t = meet(at.x - x[b], at.y - y[b], sx[b], sy[b], at.fall)
                if (t < first) {
                    first = t
                    ball = b
                    other = -1
                    edge = -1
                    corner = -1
                    pocket = p
                }
            }
            val edges = PoolTable.edges
            for (e in 0 until edges.size / 4) {
                val nx = PoolTable.normals[2 * e]
                val ny = PoolTable.normals[2 * e + 1]
                val closing = -(sx[b] * nx + sy[b] * ny)
                if (closing <= 0) continue
                val away = (x[b] - edges[4 * e]) * nx + (y[b] - edges[4 * e + 1]) * ny
                if (away < 0) continue
                val t = maxOf(0f, (away - PoolTable.RADIUS) / closing)
                if (t >= first) continue
                val ax = x[b] + sx[b] * t - edges[4 * e]
                val ay = y[b] + sy[b] * t - edges[4 * e + 1]
                val ex = edges[4 * e + 2] - edges[4 * e]
                val ey = edges[4 * e + 3] - edges[4 * e + 1]
                val along = ax * ex + ay * ey
                if (along < 0 || along > ex * ex + ey * ey) continue
                first = t
                ball = b
                other = -1
                edge = e
                corner = -1
                pocket = -1
            }
            val corners = PoolTable.corners
            for (c in 0 until corners.size / 2) {
                val t = meet(corners[2 * c] - x[b], corners[2 * c + 1] - y[b], sx[b], sy[b], PoolTable.RADIUS)
                if (t < first) {
                    first = t
                    ball = b
                    other = -1
                    edge = -1
                    corner = c
                    pocket = -1
                }
            }
        }

        val part = first / dt
        for (k in 0 until count) {
            val b = moving[k]
            x[b] += sx[b] * first
            y[b] += sy[b] * first
            vx[b] += (nextVx[b] - vx[b]) * part
            vy[b] += (nextVy[b] - vy[b]) * part
            wx[b] += (nextWx[b] - wx[b]) * part
            wy[b] += (nextWy[b] - wy[b]) * part
            out.paths?.let { if (hypot(vx[b] - wx[b], vy[b] - wy[b]) > SLIPPING) it[b].add(Pt(x[b], y[b])) }
        }
        when {
            ball < 0 -> Unit
            pocket >= 0 -> {
                present = present and (1 shl ball).inv()
                out.paths?.let { it[ball].add(Pt(x[ball], y[ball])) }
                out.pocket[ball] = pocket
                out.potted[out.pots++] = ball
                vx[ball] = 0f
                vy[ball] = 0f
            }
            other >= 0 -> collide(ball, other, physics, out)
            edge >= 0 -> {
                rebound(ball, PoolTable.normals[2 * edge], PoolTable.normals[2 * edge + 1], physics, out)
                if (PoolTable.isCushion(edge)) {
                    out.cushions[ball]++
                    if (ball == 0 && out.first < 0) out.kicks++
                }
            }
            else -> {
                val nx = x[ball] - PoolTable.corners[2 * corner]
                val ny = y[ball] - PoolTable.corners[2 * corner + 1]
                val away = hypot(nx, ny)
                rebound(ball, nx / away, ny / away, physics, out)
            }
        }
        return true
    }

    private val nextVx = FloatArray(n)
    private val nextVy = FloatArray(n)
    private val nextWx = FloatArray(n)
    private val nextWy = FloatArray(n)

    /** What friction does to a ball in a step: its speeds at the end, and its mean speed. */
    private fun slow(b: Int, dt: Float) {
        val slipX = vx[b] - wx[b]
        val slipY = vy[b] - wy[b]
        val slip = hypot(slipX, slipY)
        var ex = vx[b]
        var ey = vy[b]
        if (slip > SLIPPING) {
            // Friction pushes against the slip, and turns the ball until it rolls.
            val push = minOf(SLIDE * dt, slip / 3.5f)
            ex -= slipX / slip * push
            ey -= slipY / slip * push
            nextWx[b] = wx[b] + slipX / slip * push * 2.5f
            nextWy[b] = wy[b] + slipY / slip * push * 2.5f
            nextVx[b] = ex
            nextVy[b] = ey
            sx[b] = (vx[b] + ex) / 2
            sy[b] = (vy[b] + ey) / 2
            return
        }
        val v = hypot(ex, ey)
        val lost = ROLL * dt
        if (lost >= v) {
            // It stops in this step, after v² / 2a.
            val run = if (v == 0f) 0f else v / (2 * ROLL) / dt
            sx[b] = ex * run
            sy[b] = ey * run
            ex = 0f
            ey = 0f
        } else {
            ex *= 1 - lost / v
            ey *= 1 - lost / v
            sx[b] = (vx[b] + ex) / 2
            sy[b] = (vy[b] + ey) / 2
        }
        nextVx[b] = ex
        nextVy[b] = ey
        nextWx[b] = ex
        nextWy[b] = ey
    }

    /** When a ball that moves at ([ux], [uy]) gets within [radius] of a point at ([dx], [dy]) from it. */
    private fun meet(dx: Float, dy: Float, ux: Float, uy: Float, radius: Float): Float {
        val closing = dx * ux + dy * uy
        if (closing <= 0) return Float.MAX_VALUE
        val gap = dx * dx + dy * dy - radius * radius
        if (gap <= 0) return 0f
        val speed2 = ux * ux + uy * uy
        val root = closing * closing - speed2 * gap
        if (root <= 0) return Float.MAX_VALUE
        return gap / (closing + sqrt(root))
    }

    private fun collide(a: Int, b: Int, physics: PoolPhysics, out: PoolShot) {
        var nx = x[b] - x[a]
        var ny = y[b] - y[a]
        val distance = hypot(nx, ny)
        nx /= distance
        ny /= distance
        val along = (vx[a] - vx[b]) * nx + (vy[a] - vy[b]) * ny
        val push = along * (1 + physics.bounce) / 2
        if (push <= 0) {
            // They separate, but the slide of one of them pushes it back: let them roll.
            for (c in intArrayOf(a, b)) {
                wx[c] = vx[c]
                wy[c] = vy[c]
            }
            return
        }
        vx[a] -= push * nx
        vy[a] -= push * ny
        vx[b] += push * nx
        vy[b] += push * ny
        for (c in intArrayOf(a, b)) {
            wx[c] = physics.follow * wx[c] + (1 - physics.follow) * vx[c]
            wy[c] = physics.follow * wy[c] + (1 - physics.follow) * vy[c]
        }
        out.touched[a] = out.touched[a] or (1 shl b)
        out.touched[b] = out.touched[b] or (1 shl a)
        if (out.first < 0 && (a == 0 || b == 0)) {
            out.first = a + b
            out.hitX = x[0]
            out.hitY = y[0]
            out.push = push * push
        }
        out.paths?.let {
            it[a].add(Pt(x[a], y[a]))
            it[b].add(Pt(x[b], y[b]))
        }
    }

    private fun rebound(b: Int, nx: Float, ny: Float, physics: PoolPhysics, out: PoolShot) {
        val into = vx[b] * nx + vy[b] * ny
        if (into < 0) {
            vx[b] -= (1 + physics.cushion) * into * nx
            vy[b] -= (1 + physics.cushion) * into * ny
        }
        wx[b] = vx[b]
        wy[b] = vy[b]
        out.paths?.let { it[b].add(Pt(x[b], y[b])) }
    }

    private companion object {
        /** Speed lost in a unit of time by a ball that rolls. */
        const val ROLL = 0.5f
        /** The same by a ball that slides. */
        const val SLIDE = 6f
        const val SLIPPING = 0.3f
        const val SLOWEST = 0.4f
        /** The part of its speed that a ball may lose in a step. */
        const val SLOW_DOWN = 0.08f
        const val MOST_STEPS = 3000
    }
}

/** The difference between two directions, in radians from -π to π. */
internal fun turnFrom(a: Float, b: Float): Float {
    var d = (b - a) % (2 * PI.toFloat())
    if (d > PI.toFloat()) d -= 2 * PI.toFloat()
    if (d < -PI.toFloat()) d += 2 * PI.toFloat()
    return if (abs(d) < 1e-9f) 0f else d
}
