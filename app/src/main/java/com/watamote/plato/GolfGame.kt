package com.watamote.plato

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import com.watamote.plato.core.Aim
import com.watamote.plato.core.AimReader
import com.watamote.plato.core.Area
import com.watamote.plato.core.Arrow
import com.watamote.plato.core.ArrowScale
import com.watamote.plato.core.Blob
import com.watamote.plato.core.Ending
import com.watamote.plato.core.Failure
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Ground
import com.watamote.plato.core.Plan
import com.watamote.plato.core.PowerModel
import com.watamote.plato.core.Pt
import com.watamote.plato.core.RollTrack
import com.watamote.plato.core.Scene
import com.watamote.plato.core.SceneDetector
import com.watamote.plato.core.ShotPlanner
import com.watamote.plato.core.StrengthReader
import com.watamote.plato.core.Turn
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Mini golf. It shows where to aim and how strong, then watches every shot roll: that tells how
 * strong the next ones have to be.
 */
class GolfGame(host: Host) : Game(host) {
    private class Advice(val scene: Scene, val plan: Plan, val percent: Float) {
        val angle = plan.shot.let { (a, b) -> atan2(b.y - a.y, b.x - a.x) }
    }

    /** @param seenAt when the screen showed it, in nanoseconds */
    private class Spot(val seenAt: Long, val at: Pt)

    /** What is written above the course. */
    private data class Words(val title: String, val subtitle: String, val aligned: Boolean)

    /** A shot that was just played. Times in milliseconds are those of [SystemClock.uptimeMillis]. */
    private class Roll(val scene: Scene, val aim: Aim, val track: RollTrack, var last: Spot) {
        val startedAt = SystemClock.uptimeMillis()
        var speed = 0f
        /** Where it was last seen away from the start: a ball that falls into the water comes back. */
        var away: Pt? = null
        var seenAt = startedAt
        var movedAt = startedAt
        var lostAt = 0L
        var misses = 0
        var images = 0
    }

    private val settings = host.context.getSharedPreferences("golf", Context.MODE_PRIVATE)
    private val power = settings.getString(SAVED, null)?.let { PowerModel.load(it) }
        ?: PowerModel.load(settings.getString(OLD, null).orEmpty(), doubt = 0.25f)
    private val arrows = ArrowScale.load(settings.getString(ARROWS, "").orEmpty())

    private var badgeColor: Int? = null
    private var tappedColor: Int? = null
    private var ballHint: Pt? = null
    private var holeHint: Pt? = null
    private var asksForHole = false
    /** The last one that was seen. */
    private var course: Scene? = null
    /** Where the ball was at the last look, and since when. */
    private var ballAt: Pt? = null
    private var ballSince = 0L
    /** What the last look saw. */
    private var frame: Frame? = null
    private var turn: Turn? = null
    /** The course while the other player has it, before anything is written over it. */
    private var before: Frame? = null
    private var beforeAt = 0L

    private var advice: Advice? = null
    private var onOwnTurn = false
    private var goneStreak = 0
    private var imageAt = 0L
    private var skippedAt = 0L
    private var aim: Aim? = null
    /** When the arrow vanished, or 0. Nothing of ours is drawn then: the ball may be leaving. */
    private var aimLostAt = 0L
    private var drawn: Words? = null
    private var drawnAt = 0L
    private var restingAt = 0L
    private val leaving = ArrayList<Spot>()
    private var roll: Roll? = null
    /** Shots that ended in the water, and where they were played from. */
    private val failures = ArrayList<Failure>()
    private var failedFrom: Pt? = null
    private var timeOrigin = 0L
    private var lastMeasure = "aucun"
    private var lastWritten: Int? = null

    /** It checks where the ball is only now and then, and follows the images by itself. */
    override val pace = 200L

    override val area get() = course?.arena?.let { Area(it.minX, it.minY, it.maxX + 1, it.maxY + 1) }

    override fun placeForText(frame: Frame) = SceneDetector.findArena(frame)?.let { textY(it) }

    override fun look(sight: Sight, asked: Boolean): Look {
        turn = sight.turn
        if (turn == null && !asked) {
            // My turn starts under a bubble that hides a part of the course.
            if (course != null && sight.time - beforeAt > BEFORE_MS) {
                beforeAt = sight.time
                before = sight.frame?.takeIf { now -> SceneDetector.findArena(now)?.let { !SceneDetector.isAnnouncing(now, it) } == true }
            }
            ballAt = null
            ballSince = sight.time
            return Look.ABSENT
        }
        var now = sight.frame ?: return Look.ABSENT
        val arena = SceneDetector.findArena(now) ?: return Look.ABSENT
        val wasAt = ballAt
        val ball = (tappedColor ?: turn?.ballColor ?: badgeColor)?.let { SceneDetector.locateBall(now, arena, it) }
        ballAt = ball
        if (if (ball == null || wasAt == null) ball != wasAt else distance(ball, wasAt) >= 1.5f) ballSince = sight.time
        if (SceneDetector.isAnnouncing(now, arena)) {
            val old = before?.takeIf { sight.time - beforeAt < RECENT_MS } ?: return Look.MOVING
            now = SceneDetector.withoutBubble(now, old, arena, ball ?: return Look.MOVING) ?: return Look.MOVING
        }
        frame = now
        return if (sight.time - ballSince >= RESTING_MS) Look.READY else Look.MOVING
    }

    override fun think(asked: Boolean) {
        val frame = frame ?: return host.rest()
        val turn = turn
        turn?.ballColor?.let { badgeColor = it }
        var scene = SceneDetector.detect(frame, badgeColor, ballHint, holeHint) ?: return host.rest()

        // A hole tapped on a previous map must not survive a map change.
        if (holeHint != null && isNewCourse(scene)) {
            holeHint = null
            scene = SceneDetector.detect(frame, badgeColor, ballHint, null) ?: return host.rest()
        }
        // A custom ball skin does not follow the badge color: fall back to the one tapped earlier.
        if (scene.ball == null && tappedColor != null) {
            scene = SceneDetector.detect(frame, tappedColor, null, holeHint) ?: return host.rest()
        }
        if (ballHint != null) tappedColor = scene.ballColor
        ballHint = null
        course = scene

        when {
            scene.ball == null -> missing(scene, "Balle introuvable", "Touche ta balle", hole = false, asked)
            scene.holes.isEmpty() -> missing(scene, "Trou introuvable", "Touche le trou", hole = true, asked)
            else -> {
                val started = SystemClock.uptimeMillis()
                if (failedFrom?.let { distance(it, scene.ball!!) < 3f } != true) failures.clear()
                val plan = ShotPlanner.plan(scene, power, failures)
                Log.d(TAG, "planning took ${SystemClock.uptimeMillis() - started} ms")
                if (plan == null) host.message("Pas de tir trouvé", textY(scene.arena))
                else host.present(this, needsTurn = turn != null) {
                    onOwnTurn = turn != null
                    show(Advice(scene, plan, (plan.percent * (1 + host.options.golfCorrection / 100f)).coerceIn(1f, 100f)))
                }
            }
        }
    }

    private fun missing(scene: Scene, what: String, prompt: String, hole: Boolean, asked: Boolean) {
        if (!asked) return host.askForTap("$what : touche le bouton rond", textY(scene.arena))
        asksForHole = hole
        host.ask(this, prompt)
    }

    override fun onPointed(at: Pt) {
        if (asksForHole) holeHint = at else ballHint = at
    }

    private fun isNewCourse(scene: Scene): Boolean {
        val walls = course?.walls ?: return false
        return walls.size != scene.walls.size || walls.indices.count { walls[it] != scene.walls[it] } > walls.size / 100
    }

    private fun show(found: Advice) {
        advice = found
        goneStreak = 0
        aim = null
        aimLostAt = 0
        roll = null
        restingAt = 0
        leaving.clear()
        Log.d(TAG, "advised ${found.percent} % at ${Math.toDegrees(found.angle.toDouble())} degrees, ${found.plan.ending}")
        draw(found)
    }

    // --- Until the ball leaves ---

    override fun follow(sight: Sight) {
        // No image comes while nothing changes: the last one before that may be among those skipped.
        if (skippedAt > imageAt) see(skippedAt)
        roll?.let { return checkEnd(it) }
        val a = advice ?: return host.reset()
        val ball = a.scene.ball ?: return host.reset()
        val frame = sight.frame ?: return
        val moved = a.scene.ballColor?.let { !SceneDetector.isBallAt(frame, ball, it) } ?: false
        val over = onOwnTurn && sight.turn == null
        goneStreak = if (moved || over) goneStreak + 1 else 0
        if (goneStreak >= 3) {
            advice = null
            return host.reset()
        }
        if (aimLostAt != 0L && SystemClock.uptimeMillis() - aimLostAt > GIVEN_UP_MS) {
            aim = null
            aimLostAt = 0
        }
        if (aimLostAt == 0L && !moved && words(a) != drawn) draw(a)
    }

    override fun onImage(shownAt: Long) {
        if (shownAt - imageAt < if (roll != null) ROLL_NS else AIM_NS) skippedAt = shownAt else see(shownAt)
    }

    private fun see(shownAt: Long) {
        imageAt = shownAt
        val rolling = roll
        if (rolling != null) followRoll(rolling, shownAt) else advice?.let { watchAim(it, shownAt) }
    }

    private fun watchAim(a: Advice, shownAt: Long) {
        val scene = a.scene
        val ball = scene.ball ?: return
        val color = scene.ballColor ?: return
        val area = host.around(ball, AIM_RADIUS)
        val part = host.grab(area) ?: return
        val inPart = Pt(ball.x - area.left, ball.y - area.top)

        val now = AimReader.read(part, inPart)?.let { aimOf(it, ball) }
        if (now == null && aim != null && aimLostAt == 0L) {
            // Played, or given up. A ball that goes where we said would be hidden by our drawing.
            aimLostAt = SystemClock.uptimeMillis()
            hide()
        }
        val resting = SceneDetector.isBallAt(part, inPart, color)
        var here = SceneDetector.locateBall(part, area, scene)
        // After a strong shot it can be far away already.
        if (here == null && !resting && aim != null) here = host.grab()?.let { SceneDetector.locateBall(it, scene.arena, color) }
        // The arrow sticks to the ball and can shift what is seen of it a little.
        if (here != null && distance(here, ball) > if (now != null) 4f else 1.5f) {
            leaving.add(Spot(shownAt, here))
            val played = aim ?: return
            if (leaving.size > 1 || distance(here, ball) > 6f) start(scene, played, ball, shownAt)
            return
        }
        if (resting) {
            restingAt = shownAt
            leaving.clear()
        }
        if (now != null) {
            aim = now
            aimLostAt = 0
        } else if (!resting) {
            // Gone, and still under our drawing or something else.
            aim?.let { return start(scene, it, ball, shownAt) }
        }
        if (aimLostAt == 0L && SystemClock.uptimeMillis() - drawnAt >= REDRAW_MS && words(a) != drawn) draw(a)
    }

    /** The game writes the strength behind the ball. If that cannot be read, the length of the arrow tells it. */
    private fun aimOf(arrow: Arrow, ball: Pt): Aim {
        val area = host.around(ball, WRITTEN_RADIUS)
        val scale = host.scale
        val inPart = Pt(ball.x * scale - (area.left * scale).toInt(), ball.y * scale - (area.top * scale).toInt())
        val written = host.grabSharp(area)?.let { StrengthReader.read(it, scale, inPart, arrow.angle) }
        lastWritten = written ?: lastWritten
        return arrows.aim(arrow, written)
    }

    private fun hide() {
        drawn = null
        host.ui { show(OverlayContent()) }
    }

    // --- While the ball rolls ---

    private fun start(scene: Scene, played: Aim, ball: Pt, shownAt: Long) {
        hide()
        host.ui { setBubbleState(BubbleView.State.IDLE) }
        val track = RollTrack(scene, played)
        val gone = leaving.firstOrNull()?.seenAt ?: shownAt
        val rest = if (restingAt in 1 until gone) restingAt else gone - AIM_NS
        timeOrigin = rest
        track.add(0f, ball)
        for (s in leaving) track.add(seconds(s.seenAt), s.at)
        roll = Roll(scene, played, track, leaving.lastOrNull() ?: Spot(rest, ball)).apply {
            speed = distance(ball, last.at) / ((last.seenAt - rest) / 1e9f).coerceAtLeast(0.02f)
        }
        leaving.clear()
        Log.d(TAG, "shot played at $played, last strength read $lastWritten")
    }

    private fun followRoll(r: Roll, shownAt: Long) {
        val passed = (shownAt - r.last.seenAt) / 1e9f
        // It can come back from a wall: look all around.
        val area = host.around(r.last.at, 16f + 1.3f * r.speed * passed)
        val here = host.grab(area)?.let { SceneDetector.locateBall(it, area, r.scene) }
            ?: host.grab()?.let { SceneDetector.locateBall(it, r.scene.arena, r.scene.ballColor ?: return) }
        val now = SystemClock.uptimeMillis()
        if (here == null) {
            if (r.lostAt == 0L) r.lostAt = now
            r.misses++
            return
        }
        r.images++
        r.track.add(seconds(shownAt), here)
        val moved = distance(here, r.last.at)
        if (moved > 0.7f) r.movedAt = now
        r.speed = moved / passed.coerceAtLeast(0.005f)
        r.last = Spot(shownAt, here)
        if (r.scene.ball?.let { distance(it, here) > 20f } == true) r.away = here
        r.seenAt = now
        r.lostAt = 0
        r.misses = 0
    }

    private fun checkEnd(r: Roll) {
        val now = SystemClock.uptimeMillis()
        // Several images without it: on a slow phone, that takes longer.
        val lost = r.lostAt != 0L && now - r.lostAt > if (r.misses >= 3) LOST_MS else 3 * LOST_MS
        val still = r.lostAt == 0L && now - r.movedAt > STILL_MS
        if (!lost && !still && now - r.startedAt < LONGEST_MS) return
        roll = null
        advice = null
        val rest = if (still) host.grab()?.let { SceneDetector.locateBall(it, r.scene.arena, r.scene.ballColor ?: 0) } else null
        if (rest != null) r.track.add(seconds(r.last.seenAt) + (now - r.seenAt) / 1000f, rest)
        learn(r, rest)
        if (fellInWater(r)) {
            failures.add(Failure(r.aim.angle, r.aim.percent))
            failedFrom = r.scene.ball
        }
        host.reset()
    }

    private fun fellInWater(r: Roll): Boolean {
        val last = r.away ?: return false
        if (r.scene.holes.any { distance(it, last) < NEAR }) return false
        return r.scene.water.indices.any { r.scene.water[it] && hypot(it % r.scene.width - last.x, it / r.scene.width - last.y) < NEAR }
    }

    private fun learn(r: Roll, rest: Pt?) {
        val lesson = if (r.aim.sure) r.track.measure(power, isGone = r.lostAt != 0L) else null
        val told = lesson?.told.orEmpty()
        val learned = power.learn(told)
        lesson?.arrival?.let { power.learnArrival(it) }
        val belt = if (rest != null && r.aim.sure) ShotPlanner.belt(r.scene, r.aim.angle, r.aim.percent, rest, power) else null
        belt?.let { power.learnBelt(it) }
        settings.edit().putString(SAVED, power.save()).putString(ARROWS, arrows.save()).apply()
        lastMeasure = "${r.aim.percent.roundToInt()} %, ${r.images} images, " + when {
            !r.aim.sure -> "force inconnue"
            told.isEmpty() -> "pas compris"
            !learned -> "refusé"
            else -> "${told[0].speed.roundToInt()} px/s, " + told.joinToString { "${name(it.ground)} à ${(it.doubt * 100).roundToInt()} % près" }
        } + (lesson?.arrival?.let { ", trou à ${it.percent.roundToInt()} % : " + if (it.fell) "dedans" else "passé dessus" } ?: "")
        Log.d(TAG, "measured: $lastMeasure, " + told.joinToString { "${it.ground} ${it.law} rebound ${it.rebound}" } + ", belt $belt")
    }

    override fun choices(): List<MenuView.Item> {
        val now = host.options.golfCorrection
        fun choice(label: String, change: Int) = MenuView.Item(label) {
            host.options.golfCorrection = now + change
            host.recompute()
        }
        val setting = if (now == 0) "" else " (réglé à ${if (now > 0) "+" else "−"}${abs(now)} %)"
        return listOf(choice("Force : un peu plus$setting", CORRECTION), choice("Force : un peu moins", -CORRECTION))
    }

    /** Since the ball was last seen lying still. */
    private fun seconds(nanos: Long) = (nanos - timeOrigin) / 1e9f

    // --- Drawing ---

    private fun words(a: Advice): Words {
        val plan = a.plan
        val wanted = a.percent.roundToInt()
        val current = aim
        // One percent more changes a weak shot a lot, and a strong one very little.
        val aligned = current != null && current.sure &&
            abs(current.percent - a.percent) <= (a.percent * 0.08f).coerceIn(1f, 3f) &&
            abs(turnBetween(current.angle, a.angle)) <= 1f * PI.toFloat() / 180

        val what = when {
            plan.ending == Ending.PORTAL -> "portail"
            plan.ending == Ending.HOLE -> "dans le trou"
            plan.bounces > 1 -> "${plan.bounces} rebonds"
            plan.bounces == 1 -> "1 rebond"
            else -> "approche"
        }
        val detail = when {
            aligned -> "Force $wanted %"
            current != null -> "Toi : ${current.percent.roundToInt()} %" + if (current.sure) "" else " ou plus"
            power.learned(a.scene.groundAt(a.plan.shot[0])) == 0 -> "Force estimée : je la corrige en regardant ton coup"
            else -> "Pointe de la flèche blanche dans le rond"
        }
        return Words(if (aligned) "Parfait, lâche !" else "Force $wanted % · $what", detail, aligned)
    }

    private fun draw(a: Advice) {
        val (scene, plan) = a.scene to a.plan
        val ball = scene.ball ?: return
        val words = words(a)
        drawn = words
        drawnAt = SystemClock.uptimeMillis()
        val length = arrows.tip(a.percent)
        val content = OverlayContent(
            title = words.title,
            subtitle = words.subtitle,
            textY = textY(scene.arena) * host.scale,
            good = words.aligned,
            golf = GolfDrawing(
                ballRadius = scene.ballRadius * host.scale,
                aiming = aim != null,
                target = screen(Pt(ball.x + length * cos(a.angle), ball.y + length * sin(a.angle))),
                longest = arrows.tip(100f) * host.scale,
                aligned = words.aligned,
                shot = plan.shot.map(::screen),
                stops = plan.ending == Ending.STOP,
                next = plan.next.map(::screen)
            ),
            debug = if (host.debug) picture(scene) else null,
            debugScale = host.scale,
            notes = if (host.debug) numbers(scene) else emptyList()
        )
        host.ui { show(content) }
    }

    private fun turnBetween(a: Float, b: Float): Float {
        val d = a - b
        return atan2(sin(d), cos(d))
    }

    private fun distance(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)

    /** Above the course: the hand that aims does not hide it. */
    private fun textY(arena: Blob) = arena.minY - 44f

    private fun picture(scene: Scene): Bitmap {
        val ball = scene.ball
        val pixels = IntArray(scene.width * scene.height) {
            val x = it % scene.width
            val y = it / scene.width
            when {
                scene.walls[it] -> Color.argb(120, 255, 0, 255)
                scene.obstacles[it] -> Color.argb(130, 255, 0, 0)
                scene.water[it] -> Color.argb(100, 0, 0, 160)
                scene.carpets[it].toInt() != 0 -> Color.argb(90, 255, 160, 0)
                y !in scene.arena.minY..scene.arena.maxY -> Color.TRANSPARENT
                // Only dots, and none on the ball: what is below is still being read.
                x % 8 > 1 || y % 8 > 1 -> Color.TRANSPARENT
                ball != null && hypot(x - ball.x, y - ball.y) < scene.ballRadius + 4 -> Color.TRANSPARENT
                else -> DOTS[scene.grounds[it].toInt()]
            }
        }
        return Bitmap.createBitmap(pixels, scene.width, scene.height, Bitmap.Config.ARGB_8888)
    }

    /** What was measured so far. */
    private fun numbers(scene: Scene): List<String> {
        val present = Ground.values().filter { ground -> scene.grounds.count { it.toInt() == ground.ordinal } > 1000 && ground != Ground.OTHER }
        val steps = listOf(5, 10, 25, 50, 100)
        return listOf(host.timing, "Dernier : $lastMeasure", "Distances à ${steps.joinToString()} % de force") + present.map { ground ->
            val shots = power.learned(ground)
            "${name(ground)} ($shots coup${if (shots > 1) "s" else ""}) : " + steps.joinToString { "${power.reach(ground, it.toFloat()).roundToInt()}" }
        } + listOf(
            "Trou raté si trop vite : " + listOf(15, 30, 45, 60).joinToString { "$it % ${(power.missesHole(it.toFloat()) * 100).roundToInt()} fois sur 100" },
            "Rebond %.2f, tapis %.1f, force réglée à %+d %%".format(power.rebound, power.belt, host.options.golfCorrection),
            "Flèche %.1f + %.2f x %%, %d lues".format(arrows.tip(0f), arrows.tip(1f) - arrows.tip(0f), arrows.known)
        )
    }

    private fun name(ground: Ground) = when (ground) {
        Ground.ICE -> "glace"
        Ground.GRASS -> "herbe"
        Ground.PINK -> "rose"
        Ground.SAND -> "sable"
        Ground.OTHER -> "autre sol"
    }

    private companion object {
        const val TAG = "PlatoHelper"
        /** Until version 0.5, a shot was supposed to roll on the same ground all along. */
        const val OLD = "rolls"
        const val SAVED = "rolls on grounds"
        const val ARROWS = "arrows"
        /** Up to the end of the longest arrow. */
        const val AIM_RADIUS = 174f
        /** Up to the end of the strength written by the game. */
        const val WRITTEN_RADIUS = 42f
        const val BEFORE_MS = 200L
        /** Longer ago, the other player may have moved something. */
        const val RECENT_MS = 3000L
        const val RESTING_MS = 120L
        const val AIM_NS = 40_000_000L
        const val ROLL_NS = 14_000_000L
        const val GIVEN_UP_MS = 1000L
        const val REDRAW_MS = 100L
        const val STILL_MS = 500L
        const val LOST_MS = 400L
        const val LONGEST_MS = 20_000L
        /** How far the ball can roll after it was last seen. */
        const val NEAR = 25f
        /** In percent of the strength advised. */
        const val CORRECTION = 4
        /** For each [Ground]. */
        val DOTS = intArrayOf(
            Color.rgb(0, 110, 255), Color.rgb(0, 60, 0), Color.rgb(230, 0, 110), Color.rgb(200, 100, 0), Color.TRANSPARENT
        )
    }
}
