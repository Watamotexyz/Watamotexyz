package com.watamote.plato.core

import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * What to play.
 * @param cue where the cue ball is, or has to be put
 * @param ball the one that goes into the [pocket]; 0 when nothing can be pocketed
 * @param tolerance how far from [angle] the shot still works, in radians
 * @param chance to pocket the ball, from 0 to 1
 * @param value chance to win the game, from 0 to 1, as far as it can be told
 */
class PoolAdvice(
    val kind: Kind, val cue: Pt, val angle: Float, val tolerance: Float, val power: Float,
    val ball: Int, val pocket: Int, val chance: Float, val value: Float,
    /** Where the cue ball touches the first ball, [first]. */
    val ghost: Pt, val first: Int,
    /** Until the first contact, after it, and the way of [ball]. */
    val before: List<Pt>, val after: List<Pt>, val route: List<Pt>
) {
    enum class Kind { POT, COMBO, BANK, KICK, KISS, SAFETY, BREAK }
}

/**
 * Looks for the best shot: chances to pocket come from the angles that the pockets, the balls in the
 * way and the hand of the player leave; what comes after is played by [PoolSimulator].
 * @param doubt how little is known about [physics]: 1 at first, 0 when everything is measured
 * @param hand how precisely the player aims, in radians
 * @param rival the same for the other player
 */
class PoolSolver(private val physics: PoolPhysics, private val doubt: Float = 1f, private val hand: Float = 0.0035f, private val rival: Float = 0.006f) {

    /** What one thread needs. */
    private class Desk {
        val simulator = PoolSimulator()
        val shots = Array(5) { PoolShot() }
    }

    private val desks = ThreadLocal.withInitial { Desk() }

    /** What may be true about the way the balls roll. The first one is the most likely. */
    private val worlds: List<PoolPhysics> = run {
        val far = 1.06f + 0.24f * doubt
        val soft = 0.02f + 0.06f * doubt
        fun world(reach: Float, cushion: Float, follow: Float) = physics.copy(
            reach = physics.reach * reach, cushion = (physics.cushion + cushion).coerceIn(0.3f, 0.98f),
            follow = (physics.follow + (follow - physics.follow) * doubt).coerceIn(0f, 1f)
        )
        listOf(physics, world(far, soft, 0f), world(1 / far, -soft, 0f), world(1 / far, soft, 1f), world(far, -soft, 1f))
    }

    // --- Angles ---

    /** The directions in which a ball goes into a pocket. */
    internal class Lane(val ball: Int, val pocket: Int, val low: Float, val high: Float, val length: Float)

    /** The directions of the cue ball that send a ball into one. [cut]: how thin the other ball is hit. */
    internal class Sight(val lane: Lane, val angle: Float, val half: Float, val cut: Float, val run: Float)

    /** A shot to think about. */
    private class Try(val balls: PoolBalls, val angle: Float, val half: Float, val power: Float, val chance: Float, val target: Int, val pocket: Int, val run: Float = 200f) {
        @Volatile var value = -1f
        @Volatile var success = chance

        /** The same shot when it was looked at less far ahead. */
        var before: Try? = null

        fun again() = Try(balls, angle, half, power, chance, target, pocket, run)
    }

    internal fun lanes(balls: PoolBalls, wanted: Int): List<Lane> {
        val out = ArrayList<Lane>()
        for (b in 1 until PoolTable.BALLS) {
            if (wanted shr b and 1 == 0) continue
            for (p in PoolTable.pockets.indices) lane(balls, b, p)?.let { out.add(it) }
        }
        return out
    }

    private fun lane(balls: PoolBalls, b: Int, p: Int): Lane? {
        val r = PoolTable.RADIUS
        val x = balls.x[b]
        val y = balls.y[b]
        val pocket = PoolTable.pockets[p]
        val dx = pocket.x - x
        val dy = pocket.y - y
        val length = hypot(dx, dy)
        val ahead = atan2(dy, dx)
        var low = -asin(min(1f, pocket.fall / length))
        var high = -low
        val jaws = JAWS[p]
        for (i in 0 until 4) {
            val jx = jaws[3 * i] - x
            val jy = jaws[3 * i + 1] - y
            val a = turnFrom(ahead, atan2(jy, jx))
            val shade = asin(min(1f, GRAZE / hypot(jx, jy)))
            if (jaws[3 * i + 2] > 0) high = min(high, a - shade) else low = max(low, a + shade)
        }
        if (high - low < 0.002f) return null
        for (o in 1 until PoolTable.BALLS) {
            if (o == b || o !in balls) continue
            val ox = balls.x[o] - x
            val oy = balls.y[o] - y
            val along = (ox * dx + oy * dy) / length
            if (along <= 0 || along > length) continue
            val side = abs(ox * dy - oy * dx) / length
            if (side > 2 * r + 0.3f * along) continue
            val a = turnFrom(ahead, atan2(oy, ox))
            val shade = asin(min(1f, 2 * r / hypot(ox, oy)))
            // What is left on the wider side of it.
            if (a + shade <= low || a - shade >= high) continue
            if (high - (a + shade) > (a - shade) - low) low = max(low, a + shade) else high = min(high, a - shade)
            if (high - low < 0.002f) return null
        }
        return Lane(b, p, ahead + low, ahead + high, length)
    }

    /** How the cue ball can send a ball down a lane, if nothing is in the way. */
    internal fun sight(balls: PoolBalls, lane: Lane): Sight? {
        val r = PoolTable.RADIUS
        val cx = balls.x[0]
        val cy = balls.y[0]
        val bx = balls.x[lane.ball] - cx
        val by = balls.y[lane.ball] - cy
        val straight = atan2(by, bx)
        // From straight ahead, how far to the side the other ball may leave.
        val middle = turnFrom(straight, (lane.low + lane.high) / 2)
        val width = (lane.high - lane.low) / 2
        if (abs(middle) - width > THINNEST) return null
        val from = max(middle - width, -THINNEST)
        val to = min(middle + width, THINNEST)
        if (to <= from) return null
        fun aim(side: Float): Float {
            val gx = bx - 2 * r * cos(straight + side)
            val gy = by - 2 * r * sin(straight + side)
            return turnFrom(straight, atan2(gy, gx))
        }
        // The more the cue ball aims to one side, the more the other ball leaves to the other one.
        var low = aim(to)
        var high = aim(from)
        if (high <= low) return null
        val best = (from + to) / 2
        val gx = cx + bx - 2 * r * cos(straight + best)
        val gy = cy + by - 2 * r * sin(straight + best)
        if (!PoolTable.isInside(gx, gy)) return null
        val run = hypot(gx - cx, gy - cy)
        for (o in 1 until PoolTable.BALLS) {
            if (o == lane.ball || o !in balls) continue
            val ox = balls.x[o] - cx
            val oy = balls.y[o] - cy
            val away = hypot(ox, oy)
            val a = turnFrom(straight, atan2(oy, ox))
            if (abs(a) > 1.5f) continue
            val along = away * cos(a)
            val side = away * sin(a)
            if (abs(side) < 2 * r && along - sqrt(4 * r * r - side * side) > run + 1) continue
            if (along > run + 2 * r) continue
            val shade = asin(min(1f, 2 * r / away))
            if (a + shade <= low || a - shade >= high) continue
            if (high - (a + shade) > (a - shade) - low) low = max(low, a + shade) else high = min(high, a - shade)
            if (high - low < 0.0008f) return null
        }
        val angle = (low + high) / 2
        return Sight(lane, straight + angle, (high - low) / 2, abs(turnFrom(angle, best)), run)
    }

    /** The chance to aim within [half] of the right direction. */
    internal fun chance(half: Float, run: Float, hand: Float): Float {
        val spread = hypot(hand, SEEN / run)
        return bell(half / (spread * 1.41421f))
    }

    /** The best chance of a player to pocket something from here. */
    private fun easiest(balls: PoolBalls, rules: PoolRules, hand: Float, inHand: Boolean): Float {
        val wanted = rules.wanted(balls.present)
        val first = rules.targets(balls.present)
        var best = 0f
        for (b in 1 until PoolTable.BALLS) {
            if (wanted and first shr b and 1 == 0) continue
            for (p in PoolTable.pockets.indices) {
                val lane = lane(balls, b, p) ?: continue
                val c = if (inHand) 0.97f * chance((lane.high - lane.low) * 0.11f, 120f, hand)
                else sight(balls, lane)?.let { chance(it.half, it.run, hand) } ?: continue
                best = max(best, c)
            }
        }
        return best
    }

    // --- Who will win ---

    private fun left(present: Int, rules: PoolRules): Int = when {
        rules.mode == PoolMode.NINE -> max(1, Integer.bitCount(present and PoolRules.CUE.inv()))
        rules.mode == PoolMode.CUTTHROAT -> Integer.bitCount(rules.targets(present)).coerceIn(1, 8)
        rules.isOpen -> min(Integer.bitCount(present and PoolRules.SOLIDS), Integer.bitCount(present and PoolRules.STRIPES)) + 1
        else -> Integer.bitCount(present and rules.mine) + 1
    }

    /**
     * The chance to win of the player who shoots.
     * @param chance to pocket something now
     * @param mine whether that player is the one we help
     */
    private fun standing(present: Int, rules: PoolRules, chance: Float, mine: Boolean): Float {
        val m = left(present, rules)
        val tables = if (mine) MINE else THEIRS
        if (rules.mode == PoolMode.NINE) return chance * tables[2][m - 1][0] + (1 - chance) * tables[3][m][0]
        val o = if (rules.mode == PoolMode.CUTTHROAT) min(8, max(1, Integer.bitCount(present and rules.mine)))
        else if (rules.isOpen) max(Integer.bitCount(present and PoolRules.SOLIDS), Integer.bitCount(present and PoolRules.STRIPES)) + 1
        else left(present, rules.swapped())
        return chance * tables[0][m - 1][o] + (1 - chance) * tables[1][m][o]
    }

    /** My chance to win after a shot of mine. [depth]: how many more shots of mine to play in mind. */
    private fun after(shot: PoolShot, present: Int, rules: PoolRules, breaking: Boolean, depth: Int, desk: Desk): Float {
        val verdict = rules.judge(shot, present, breaking)
        if (rules.mode == PoolMode.TRICK && !breaking) return tricks(shot, verdict)
        val balls = shot.balls
        return when (verdict.end) {
            PoolRules.End.WON -> 1f
            PoolRules.End.LOST -> 0f
            PoolRules.End.AGAIN -> if (depth > 0) plan(balls, verdict.rules, depth, desk)
            else standing(balls.present, verdict.rules, easiest(balls, verdict.rules, hand, false), true)
            PoolRules.End.PASS -> {
                // A ball pocketed the wrong way can leave the other player without any.
                1 - standing(balls.present or PoolRules.CUE, verdict.rules, easiest(balls, verdict.rules, rival, verdict.inHand), false)
            }
        }
    }

    /** In the game of trick shots, only the points count. */
    private fun tricks(shot: PoolShot, verdict: PoolRules.Verdict): Float = when (verdict.end) {
        PoolRules.End.AGAIN, PoolRules.End.WON -> (0.5f + PoolRules.points(shot, verdict.rules.mine or PoolRules.EIGHT) / 300f).coerceAtMost(1f)
        PoolRules.End.LOST -> 0f
        PoolRules.End.PASS -> if (verdict.inHand) 0.2f else 0.3f
    }

    /** The best that I can do from here with an ordinary shot. */
    private fun plan(balls: PoolBalls, rules: PoolRules, depth: Int, desk: Desk): Float {
        val present = balls.present
        val missed = standing(present, rules, 0f, true)
        val sights = sights(balls, rules).sortedByDescending { chance(it.half, it.run, hand) }
        var best = missed
        for (s in sights.take(if (depth > 1) 3 else 2)) {
            val c = chance(s.half, s.run, hand)
            if (c < 0.15f) break
            for (harder in PLANNED) {
                val power = (least(s) * harder).coerceAtMost(1f)
                val shot = desk.simulator.play(balls, s.angle, power, physics, desk.shots[depth])
                // An ordinary shot that the simulation does not pocket is on the edge of something.
                best = max(best, c * after(shot, present, rules, false, depth - 1, desk) + (1 - c) * missed)
                if (power == 1f) break
            }
        }
        return best
    }

    internal fun sights(balls: PoolBalls, rules: PoolRules): List<Sight> {
        val targets = rules.targets(balls.present) and rules.wanted(balls.present)
        return lanes(balls, targets).mapNotNull { sight(balls, it) }
    }

    /** The power that just brings a ball to its pocket. */
    internal fun least(s: Sight): Float {
        val given = cos(s.cut) * (1 + physics.bounce) / 2
        // A ball that starts without rolling loses speed until it does.
        val slides = 1 - 0.49f * physics.follow
        return physics.power(s.run + (s.lane.length + 40) / (given * given * slides)).coerceIn(0.05f, 1f)
    }

    // --- The search ---

    /**
     * The best shot, or null when there is nothing to do.
     * @param inHand the cue ball can be put anywhere, or [breaking] behind the line
     */
    fun solve(balls: PoolBalls, rules: PoolRules, inHand: Boolean = false, breaking: Boolean = false, budget: Budget = Budget.ofMillis(LONGEST_MS)): PoolAdvice? {
        if (rules.targets(balls.present) == 0 || 0 !in balls && !inHand) return null
        if (breaking) return describe(best(breaks(balls, inHand), rules, true, 0, budget) ?: return null, rules, true)
        var tries = if (inHand) places(balls, rules) else sights(balls, rules).flatMap { attempts(balls, it, POWERS) }
        if (rules.mode == PoolMode.TRICK) tries = emptyList()
        tries = ranked(tries, rules, 0, budget.part(FIRST_MS)).take(MOST)
        if (tries.isEmpty() || tries[0].success < 0.55f) {
            val more = others(if (inHand) anywhere(balls) else balls, rules, budget.part(FIRST_MS))
            tries = (tries + ranked(more.map { it.again() }, rules, 0, budget)).sortedByDescending { it.value }.take(MOST).ifEmpty { more.sortedByDescending { it.value } }
        }
        // Then looks further ahead, with fewer and fewer of them.
        var kept = tries
        for (depth in 1..2) {
            if (budget.isOver || rules.mode == PoolMode.TRICK) break
            kept = kept.take(if (depth == 1) 16 else 6)
            val deeper = kept.map { t -> t.again().also { it.before = t } }
            if (!evaluate(deeper, rules, false, depth, budget)) break
            kept = deeper.sortedByDescending { it.value }
        }
        return describe(kept.firstOrNull() ?: return null, rules, false)
    }

    private fun attempts(balls: PoolBalls, s: Sight, powers: FloatArray): List<Try> {
        val c = chance(s.half, s.run, hand)
        if (c < 0.02f) return emptyList()
        return powers.map { (least(s) * it).coerceAtMost(1f) }.distinct().map { Try(balls, s.angle, s.half, it, c, s.lane.ball, s.lane.pocket, s.run) }
    }

    private fun best(tries: List<Try>, rules: PoolRules, breaking: Boolean, depth: Int, budget: Budget): Try? {
        evaluate(tries, rules, breaking, depth, budget)
        return tries.filter { it.value >= 0 }.maxByOrNull { it.value }
    }

    private fun ranked(tries: List<Try>, rules: PoolRules, depth: Int, budget: Budget): List<Try> {
        evaluate(tries, rules, false, depth, budget)
        return tries.filter { it.value >= 0 }.sortedByDescending { it.value }
    }

    /** @return whether there was enough time for all of them */
    private fun evaluate(tries: List<Try>, rules: PoolRules, breaking: Boolean, depth: Int, budget: Budget): Boolean {
        IntStream.range(0, tries.size).parallel().forEach { i -> if (!budget.isOver) evaluate(tries[i], rules, breaking, depth, desks.get()) }
        return tries.all { it.value >= 0 }
    }

    private fun evaluate(t: Try, rules: PoolRules, breaking: Boolean, depth: Int, desk: Desk) {
        val out = desk.shots[4]
        val present = t.balls.present
        if (t.half == 0f) {
            // Nothing tells the chance of this one but to play it many times.
            var sum = 0f
            var pots = 0
            val times = if (breaking) ROUGH / 2 else ROUGH
            for (i in 0 until times) {
                val world = worlds[i % worlds.size]
                val shot = desk.simulator.play(t.balls, t.angle + hand * ERRORS[i % ERRORS.size], t.power * (1 + 0.04f * ERRORS[(i * 5 + 2) % ERRORS.size]).coerceAtMost(1f), world, out)
                if (t.target > 0 && shot.isPotted(t.target)) pots++
                sum += after(shot, present, rules, breaking, 0, desk)
            }
            t.value = sum / times
            t.success = pots.toFloat() / times
            return
        }
        // The same errors for all the shots: what differs is the shots.
        var sum = 0f
        var pots = 0
        val spread = hypot(hand, SEEN / t.run)
        for (i in SHAKES.indices) {
            // Mixed in another way each time that a shot is looked at, or the luckiest ones would seem to be the best.
            val power = (t.power * (1 + 0.05f * SHAKES[(i * 4 + 2 + 3 * depth) % SHAKES.size])).coerceAtMost(1f)
            val shot = desk.simulator.play(t.balls, t.angle + spread * SHAKES[i], power, worlds[(i + 2 * depth) % worlds.size], out)
            if (shot.isPotted(t.target)) pots++
            sum += after(shot, present, rules, breaking, depth, desk)
        }
        t.success = mean(t.before?.success, pots.toFloat() / SHAKES.size, depth)
        t.value = mean(t.before?.value, sum / SHAKES.size, depth)
    }

    private fun mean(before: Float?, now: Float, times: Int) = if (before == null) now else (before * times + now) / (times + 1)

    // --- Shots that are not simple ---

    /** Tries all directions: what goes into a pocket some other way, and what leaves the other player with nothing. */
    private fun others(balls: PoolBalls, rules: PoolRules, budget: Budget): List<Try> {
        val present = balls.present
        val wanted = rules.wanted(present)
        val targets = rules.targets(present)
        val ways = (0 until DIRECTIONS).map { it * 2 * PI.toFloat() / DIRECTIONS }.filter { way -> straightAhead(balls, way).let { it == 0 || targets shr it and 1 != 0 } }
        // In any order: without enough time for all of them, no side of the table is left out.
        val order = (0 until ways.size * SCANNED.size).shuffled(Random(1))
        val all = arrayOfNulls<Try>(order.size)
        IntStream.range(0, order.size).parallel().forEach { k ->
            if (budget.isOver) return@forEach
            val i = order[k]
            val desk = desks.get()
            val angle = ways[i / SCANNED.size]
            val power = SCANNED[i % SCANNED.size]
            val shot = desk.simulator.play(balls, angle, power, physics, desk.shots[4])
            val target = (0 until shot.pots).map { shot.potted[it] }.firstOrNull { wanted shr it and 1 != 0 } ?: 0
            val pocket = shot.pocket[target]
            all[k] = Try(balls, angle, 0f, power, 0f, target, pocket).apply { value = after(shot, present, rules, false, 0, desk) }
        }
        val found = all.filterNotNull()
        val pots = found.filter { it.target > 0 }.sortedByDescending { it.value }.take(40)
        // Just around each of them, there may be a better direction.
        val desk = desks.get()
        val around = pots.take(12).flatMap { t -> listOf(-0.0015f, 0.0015f).map { Try(balls, t.angle + it, 0f, t.power, 0f, t.target, t.pocket) } }
            .filter { desk.simulator.play(balls, it.angle, it.power, physics, desk.shots[4]).run { isPotted(it.target) && pocket[it.target] == it.pocket } }
        val safe = if (rules.mode == PoolMode.TRICK) emptyList() else found.filter { it.target == 0 }.sortedByDescending { it.value }.take(40)
        return pots + around + safe
    }

    /** The ball that the cue ball touches first in this direction, or 0 when it meets a cushion before. */
    private fun straightAhead(balls: PoolBalls, angle: Float): Int {
        var nearest = Float.MAX_VALUE
        var ball = 0
        for (b in 1 until PoolTable.BALLS) {
            if (b !in balls) continue
            val dx = balls.x[b] - balls.x[0]
            val dy = balls.y[b] - balls.y[0]
            val along = dx * cos(angle) + dy * sin(angle)
            val side = dy * cos(angle) - dx * sin(angle)
            if (along > 0 && abs(side) < 2 * PoolTable.RADIUS && along < nearest) {
                nearest = along
                ball = b
            }
        }
        return ball
    }

    // --- The cue ball in hand ---

    private fun places(balls: PoolBalls, rules: PoolRules): List<Try> {
        val r = PoolTable.RADIUS
        val out = ArrayList<Try>()
        for (lane in lanes(balls, rules.targets(balls.present) and rules.wanted(balls.present))) {
            val way = (lane.low + lane.high) / 2
            val gx = balls.x[lane.ball] - 2 * r * cos(way)
            val gy = balls.y[lane.ball] - 2 * r * sin(way)
            for (cut in CUTS) for (run in RUNS) {
                val x = gx - run * cos(way + cut)
                val y = gy - run * sin(way + cut)
                if (!balls.isFree(x, y, except = 0, margin = 4f) || x < r + 6 || y < r + 6 || x > PoolTable.WIDTH - r - 6 || y > PoolTable.HEIGHT - r - 6) continue
                val placed = balls.copy().apply { put(0, x, y) }
                out.addAll(attempts(placed, sight(placed, lane) ?: continue, PLANNED))
            }
        }
        // All of them would take too long, and the surest ones are often the best.
        return out.sortedByDescending { it.chance }.take(400)
    }

    /** Somewhere to look for other shots from. */
    private fun anywhere(balls: PoolBalls): PoolBalls {
        if (0 in balls && balls.isFree(balls.x[0], balls.y[0], except = 0)) return balls
        for (y in listOf(680f, 600f, 500f, 400f, 250f)) for (x in listOf(0.5f, 0.3f, 0.7f, 0.15f, 0.85f)) {
            if (balls.isFree(x * PoolTable.WIDTH, y, except = 0)) return balls.copy().apply { put(0, x * PoolTable.WIDTH, y) }
        }
        return balls
    }

    private fun breaks(balls: PoolBalls, inHand: Boolean): List<Try> {
        val out = ArrayList<Try>()
        val highest = (1 until PoolTable.BALLS).filter { it in balls }.maxByOrNull { balls.y[it] } ?: return out
        val spots = if (inHand) listOf(0.5f, 0.42f, 0.3f, 0.58f, 0.7f).map { Pt(it * PoolTable.WIDTH, PoolTable.HEAD_LINE + 14) } else listOf(Pt(balls.x[0], balls.y[0]))
        for (at in spots) {
            val placed = balls.copy().apply { put(0, at.x, at.y) }
            val straight = atan2(balls.y[highest] - at.y, balls.x[highest] - at.x)
            for (off in listOf(0f, 0.01f, -0.01f)) for (power in listOf(0.95f, 0.8f)) out.add(Try(placed, straight + off, 0f, power, 0f, 0, 0))
        }
        return out
    }

    // --- The answer ---

    private fun describe(t: Try, rules: PoolRules, breaking: Boolean): PoolAdvice {
        val shot = PoolShot().apply { paths = Array(PoolTable.BALLS) { ArrayList() } }
        PoolSimulator().play(t.balls, t.angle, t.power, physics, shot)
        val cue = shot.paths!![0]
        val ghost = if (shot.first > 0) Pt(shot.hitX, shot.hitY) else cue.last()
        val turn = cue.indexOfFirst { it.x == ghost.x && it.y == ghost.y }.coerceAtLeast(0)
        val ball = if (t.target > 0 && (t.half > 0 || t.success > 0)) t.target else 0
        val kind = when {
            breaking -> PoolAdvice.Kind.BREAK
            ball == 0 -> PoolAdvice.Kind.SAFETY
            t.half > 0 -> PoolAdvice.Kind.POT
            PoolRules.isKiss(shot, ball) -> PoolAdvice.Kind.KISS
            PoolRules.isKick(shot, ball) -> PoolAdvice.Kind.KICK
            PoolRules.isBank(shot, ball) -> PoolAdvice.Kind.BANK
            PoolRules.isCombo(shot, ball) -> PoolAdvice.Kind.COMBO
            else -> PoolAdvice.Kind.POT
        }
        return PoolAdvice(
            kind, Pt(t.balls.x[0], t.balls.y[0]), t.angle, if (t.half > 0) min(t.half * 0.6f, 0.012f) else if (ball > 0) 0.003f else 0.01f, t.power,
            ball, t.pocket, t.success, t.value, ghost, max(shot.first, 0),
            cue.take(turn + 1), cue.drop(turn), if (ball > 0) shot.paths!![ball].toList() else emptyList()
        )
    }

    private companion object {
        /** A ball cannot be hit thinner than that, in radians. */
        const val THINNEST = 1.36f
        /** A ball whose middle passes that close to the corner of a pocket touches it, and still falls most of the time. */
        const val GRAZE = 7.5f
        /** How precisely the balls are seen, in units of the table. */
        const val SEEN = 0.2f
        const val LONGEST_MS = 800L
        /** On a slow phone, something has to be left for the next step. */
        const val FIRST_MS = 300L
        const val MOST = 60
        const val ROUGH = 20
        const val DIRECTIONS = 1440
        /** What the shots that are played are multiplied by: the least power that brings the ball to its pocket. */
        val POWERS = floatArrayOf(1.08f, 1.25f, 1.45f, 1.7f, 2.1f, 2.7f, 3.5f)
        val PLANNED = floatArrayOf(1.15f, 1.55f, 2.3f)
        val SCANNED = floatArrayOf(0.25f, 0.45f, 0.75f)
        val CUTS = floatArrayOf(0f, 0.2f, -0.2f, 0.5f, -0.5f, 0.85f, -0.85f)
        val RUNS = floatArrayOf(60f, 110f, 180f)
        /** Ten errors that are all as likely, for a hand with an error of 1 on average. */
        val SHAKES = floatArrayOf(-0.126f, 0.674f, -1.036f, 0.385f, -1.645f, 1.036f, -0.385f, 1.645f, -0.674f, 0.126f)
        /** As a bell curve spreads them. */
        val ERRORS = floatArrayOf(0f, -0.32f, 0.32f, -0.67f, 0.67f, -1.15f, 1.15f, 1.8f, -1.8f)

        /** The corners of each pocket, with the side on which they are for a ball that comes in. */
        val JAWS: Array<FloatArray> = Array(PoolTable.pockets.size) { p ->
            val pocket = PoolTable.pockets[p]
            val corners = PoolTable.corners
            val near = (0 until corners.size / 2).sortedBy { hypot(corners[2 * it] - pocket.x, corners[2 * it + 1] - pocket.y) }.take(4)
            val wayX = pocket.x - PoolTable.WIDTH / 2
            val wayY = if (p == 2 || p == 3) 0f else pocket.y - PoolTable.HEIGHT / 2
            val turned = if (p == 2 || p == 3) wayX to wayY else (if (wayX > 0) 1f else -1f) to (if (wayY > 0) 1f else -1f)
            near.flatMap {
                val cross = turned.first * (corners[2 * it + 1] - pocket.y) - turned.second * (corners[2 * it] - pocket.x)
                listOf(corners[2 * it], corners[2 * it + 1], cross)
            }.toFloatArray()
        }

        /** The part of a bell curve between -x and x, for x in units of √2 times its width. */
        fun bell(x: Float): Float {
            val t = 1 / (1 + 0.3275911f * x)
            return 1 - (((((1.061405429f * t - 1.453152027f) * t) + 1.421413741f) * t - 0.284496736f) * t + 0.254829592f) * t * exp(-x * x)
        }

        /**
         * The chance to win of a player who pockets a ball with the chance [mine] at each shot, against
         * another one with [theirs], for the balls that each one still needs: when it is their turn,
         * when it is not; then the same when both need the same balls.
         */
        private fun tables(mine: Float, theirs: Float): Array<Array<FloatArray>> {
            val turn = Array(17) { FloatArray(17) }
            val wait = Array(17) { FloatArray(17) }
            val both = 1 - (1 - mine) * (1 - theirs)
            for (m in 0..16) for (o in 0..16) {
                turn[m][o] = if (m == 0) 1f else if (o == 0) 0f else (mine * turn[m - 1][o] + (1 - mine) * theirs * wait[m][o - 1]) / both
                wait[m][o] = if (o == 0) 0f else if (m == 0) 1f else theirs * wait[m][o - 1] + (1 - theirs) * turn[m][o]
            }
            val turnAll = Array(17) { FloatArray(1) }
            val waitAll = Array(17) { FloatArray(1) }
            turnAll[0][0] = 1f
            for (k in 1..16) {
                turnAll[k][0] = (mine * turnAll[k - 1][0] + (1 - mine) * theirs * waitAll[k - 1][0]) / both
                waitAll[k][0] = theirs * waitAll[k - 1][0] + (1 - theirs) * turnAll[k][0]
            }
            return arrayOf(turn, wait, turnAll, waitAll)
        }

        /** With good advice, most balls go in; the other player misses more often. */
        const val MY_CHANCE = 0.78f
        const val THEIR_CHANCE = 0.6f
        val MINE = tables(MY_CHANCE, THEIR_CHANCE)
        val THEIRS = tables(THEIR_CHANCE, MY_CHANCE)
    }
}
