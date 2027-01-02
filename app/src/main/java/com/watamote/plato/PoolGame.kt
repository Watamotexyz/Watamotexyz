package com.watamote.plato

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.Budget
import com.watamote.plato.core.Frame
import com.watamote.plato.core.PoolAdvice
import com.watamote.plato.core.PoolAim
import com.watamote.plato.core.PoolBalls
import com.watamote.plato.core.PoolDetector
import com.watamote.plato.core.PoolLearner
import com.watamote.plato.core.PoolLesson
import com.watamote.plato.core.PoolMode
import com.watamote.plato.core.PoolPlace
import com.watamote.plato.core.PoolPower
import com.watamote.plato.core.PoolReferee
import com.watamote.plato.core.PoolRules
import com.watamote.plato.core.PoolScene
import com.watamote.plato.core.PoolSolver
import com.watamote.plato.core.PoolTable
import com.watamote.plato.core.Pt
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Billiards. It shows a shot, compares it with the line that the game draws while the player aims,
 * then looks at where the balls stop: that tells how strong the next shots have to be.
 */
class PoolGame(host: Host) : Game(host) {
    override val kind = GameKind.POOL

    /** @param where the cue ball has to be put first; null when it is at the right place */
    private class Advice(val scene: PoolScene, val shot: PoolAdvice, val where: Pt?, val rules: PoolRules)

    /** What is written above the table. */
    private data class Words(val title: String, val subtitle: String, val good: Boolean)

    /** How far the power bar was pulled, at a time in milliseconds. */
    private class Pull(val time: Long, val power: Float)

    /** A shot that was just played. */
    private class Roll(val before: PoolBalls, val aim: PoolAim?, val power: Float?, val ball: Int) {
        val startedAt = SystemClock.uptimeMillis()
        var balls: PoolBalls? = null
        var stillSince = startedAt
        var seenAt = startedAt
        /** Looks without any cue ball, one after the other, and whether it fell into a pocket. */
        var missing = 0
        var scratch = false
    }

    private val settings = host.context.getSharedPreferences("pool", Context.MODE_PRIVATE)
    private val learner by lazy { PoolLearner(settings.getString(LESSONS, "").orEmpty()) }
    private val referee = PoolReferee()

    /** What the last look saw. */
    private var scene: PoolScene? = null
    private var frameWidth = 0
    private var frameHeight = 0
    private var stillSince = 0L
    private var lookedAt = 0L
    private var hadTurn = false
    /** The balls after my last shot, until somebody moves them. */
    private var left: PoolBalls? = null
    private var leftAt = 0L
    /** That shot pocketed something: it may still be my turn. */
    private var goesOn = false

    private var advice: Advice? = null
    /** The last one: the same table gets the same answer. */
    private var answer: Advice? = null
    /** Where the cue ball in hand had to go, and how often the player put it somewhere else. */
    private var put: Advice? = null
    private var moves = 0
    private var onOwnTurn = false
    private val presence = Presence()
    private var turnLost = 0
    private var aim: PoolAim? = null
    private var aimedAt = 0L
    private var sawCue = false
    private var cueLost = 0
    private val pulls = ArrayDeque<Pull>()
    private var readyAt = 0L
    private var barLost = 0
    private var watchedAt = 0L
    private var cueAt: Pt? = null
    private var cueSince = 0L
    private var drawn: Words? = null
    private var drawnAt = 0L
    private var roll: Roll? = null
    private var lastLesson = "aucun"

    override val pace = 120L

    override val area get() = scene?.place?.let {
        // The power bar is at the left of the table.
        val from = it.toImage(PoolPower.X - 30, 0f)
        val to = it.toImage(PoolTable.WIDTH, PoolTable.HEIGHT)
        Area(from.x.toInt(), from.y.toInt(), to.x.toInt(), to.y.toInt())
    }

    override fun placeForText(frame: Frame) = PoolDetector.find(frame)?.let { textY(it) }

    override fun warmUp() {
        // The first calculation is slower than all the others.
        PoolSolver(learner.physics, learner.doubt).solve(
            PoolBalls().apply { put(0, 200f, 700f); put(1, 150f, 300f); put(9, 300f, 400f); put(8, 90f, 500f) }, PoolRules(PoolMode.EIGHT)
        )
    }

    // --- Before the advice ---

    override fun look(sight: Sight, asked: Boolean): Look {
        hadTurn = sight.turn != null
        if (!hadTurn && !asked) return Look.ABSENT
        val frame = sight.frame ?: return Look.ABSENT
        val rough = PoolDetector.find(frame) ?: return Look.ABSENT
        frameWidth = frame.width
        frameHeight = frame.height
        val now = read(rough, sight) ?: return Look.MOVING
        val before = scene?.balls
        scene = now
        if (sight.time - lookedAt > FORGOTTEN_MS || before == null || !isSame(before, now.balls, 0.8f)) stillSince = sight.time
        lookedAt = sight.time
        val still = sight.time - stillSince
        // The power bar is only there when I can play: while balls roll, or when it is not my turn yet, it is not.
        // When it stays away, our own button may be over it, or over the cue ball: it goes away if we are ready.
        val isClear = (now.power != null || asked) && (0 in now.balls || now.inHand)
        if (still < if (isClear) STILL_MS else UNCLEAR_MS) return Look.MOVING
        // My turn can show for a moment after my shot, and come back before the shot of the other player is shown.
        val same = left?.let { isSame(it, now.balls, 1f) } == true
        if (same && !goesOn && !now.inHand && !asked && sight.time - leftAt < LATE_MS) return Look.MOVING
        return Look.READY
    }

    private fun read(rough: PoolPlace, sight: Sight): PoolScene? {
        val area = rough.area(frameWidth, frameHeight)
        val image = sight.sharp(area) ?: return null
        val s = PoolDetector.read(image, rough.inside(area, host.scale), scene?.balls) ?: return null
        return PoolScene(s.place.outside(area, host.scale), s.balls, s.aim, s.power, s.inHand)
    }

    private fun isSame(a: PoolBalls, b: PoolBalls, margin: Float) =
        a.present == b.present && (0 until PoolTable.BALLS).all { it !in a || hypot(a.x[it] - b.x[it], a.y[it] - b.y[it]) < margin }

    override fun think(asked: Boolean) {
        val scene = scene ?: return host.rest()
        referee.onMyTurn(scene.balls)
        left = null
        if (referee.needsGroup) {
            if (!asked) return host.askForTap("Quelles billes sont à toi ? Touche le bouton rond", textY(scene.place))
            return host.ask(this, CHOOSE)
        }
        val rules = referee.rules
        val isBreak = referee.isBreak
        val found = answer?.takeIf { it.rules == rules && it.scene.inHand == scene.inHand && isSame(it.scene.balls, scene.balls, 1f) }?.let { Advice(scene, it.shot, it.where, rules) }
            ?: work(scene, rules, isBreak) ?: return host.message("Pas de coup trouvé", textY(scene.place))
        answer = found
        found.shot.run { Log.d(TAG, "pool: $rules, break $isBreak, in hand ${scene.inHand}, $kind $ball to $pocket, power $power, chance $chance, value $value") }
        host.present(this, needsTurn = hadTurn && !asked) { show(found) }
    }

    private fun work(scene: PoolScene, rules: PoolRules, isBreak: Boolean): Advice? {
        val balls = scene.balls
        val solver = PoolSolver(learner.physics, learner.doubt)
        if (!scene.inHand && !isBreak) return solver.solve(balls, rules, budget = Budget.ofMillis(THINK_MS))?.let { Advice(scene, it, null, rules) }
        // While the player moves the cue ball, it has to go to the same place as before.
        val before = put?.takeIf { it.rules == rules && isSame(it.scene.balls.without(0), balls.without(0), 1f) }
        val free = before?.shot ?: solver.solve(balls, rules, inHand = true, breaking = isBreak, budget = Budget.ofMillis(THINK_MS)) ?: return null
        // Once it is about there, or somewhere as good, the shot starts from there.
        val here = if (0 in balls) solver.solve(balls, rules, breaking = isBreak, budget = Budget.ofMillis(THINK_MS / 2)) else null
        val isThere = here != null && (hypot(free.cue.x - balls.x[0], free.cue.y - balls.y[0]) < CLOSE || here.value > free.value - AS_GOOD)
        if (before == null) moves = 0
        // Somebody who puts it elsewhere again and again has a reason for it.
        if (here != null && (isThere || ++moves > MOVES)) return Advice(scene, here, null, rules).also { if (before == null) put = Advice(scene, free, free.cue, rules) }
        return Advice(scene, free, free.cue, rules).also { put = it }
    }

    private fun PoolBalls.without(ball: Int) = copy().also { it.present = it.present and (1 shl ball).inv() }

    /** What we believe about the balls of the player can be wrong: they tell us. */
    override val canSkip get() = advice != null && referee.rules.mode == PoolMode.EIGHT

    override fun skip() = host.ask(this, CHOOSE)

    override fun onPointed(at: Pt) {
        val scene = scene ?: return
        val p = scene.place.toTable(at)
        val ball = (1 until PoolTable.BALLS).filter { it in scene.balls }.minByOrNull { hypot(scene.balls.x[it] - p.x, scene.balls.y[it] - p.y) } ?: return
        if (hypot(scene.balls.x[ball] - p.x, scene.balls.y[ball] - p.y) < 3 * PoolTable.RADIUS) referee.onPointed(ball)
    }

    private fun show(found: Advice) {
        advice = found
        onOwnTurn = hadTurn
        presence.start()
        turnLost = 0
        aim = found.scene.aim
        aimedAt = SystemClock.uptimeMillis()
        sawCue = false
        cueLost = 0
        pulls.clear()
        readyAt = 0
        barLost = 0
        roll = null
        cueAt = null
        draw(found)
    }

    // --- While the player aims ---

    override fun onImage(shownAt: Long) {
        val a = advice ?: return
        val now = SystemClock.uptimeMillis()
        if (roll != null || a.where != null || now - watchedAt < WATCH_MS) return
        watchedAt = now
        watch(a, now)
    }

    private fun watch(a: Advice, now: Long) {
        val place = a.scene.place
        val area = place.area(frameWidth, frameHeight)
        val image = host.grabSharp(area) ?: return
        val inside = place.inside(area, host.scale)
        val balls = a.scene.balls
        val (line, power) = PoolDetector.watch(image, inside, balls.x[0], balls.y[0])
        if (power != null) {
            readyAt = now
            barLost = 0
            pulls.addLast(Pull(now, power))
            while (pulls.size > 60) pulls.removeFirst()
        } else if (readyAt != 0L) barLost++
        // The bar goes away with the cue stick, and the cue ball leaves. Our button may be over one of them.
        val isThere = PoolDetector.isCueAt(image, inside, balls.x[0], balls.y[0])
        if (isThere) sawCue = true
        cueLost = if (sawCue && !isThere) cueLost + 1 else 0
        if (cueLost > 0 && (barLost > 0 || pulled(now) > 0) || barLost >= 4) return start(a, now)
        if (cueLost >= 8) {
            // Ball in hand: the player puts it somewhere else.
            advice = null
            return host.reset()
        }
        if (line != null) {
            aim = line
            aimedAt = now
        } else if (now - aimedAt > NO_LINE_MS) aim = null
        if (now - drawnAt >= REDRAW_MS && words(a) != drawn) draw(a)
    }

    /** How strong the shot is that was just released, or 0: the stick goes back to its place at once, what counts is just before. */
    private fun pulled(now: Long): Float {
        val last = pulls.filter { now - it.time < RELEASE_MS }.dropLastWhile { it.power < 0.02f }
        var i = last.lastIndex
        while (i > 0 && last[i - 1].power > last[i].power + 0.04f) i--
        return last.getOrNull(i)?.power ?: 0f
    }

    private fun start(a: Advice, now: Long) {
        val power = pulled(now).takeIf { it > 0 }
        Log.d(TAG, "pool: played at ${aim?.angle}, power $power, advised ${a.shot.angle} and ${a.shot.power}")
        drawn = null
        host.ui {
            show(OverlayContent())
            setBubbleState(BubbleView.State.IDLE)
        }
        roll = Roll(a.scene.balls, aim, power, a.shot.ball)
    }

    override fun follow(sight: Sight) {
        roll?.let { return followRoll(it, sight) }
        val a = advice ?: return host.reset()
        turnLost = if (onOwnTurn && sight.turn == null) turnLost + 1 else 0
        val frame = sight.frame ?: return
        if (turnLost >= 3 || presence.isGone(PoolDetector.isAt(frame, a.scene.place), sight.time)) {
            advice = null
            return host.reset()
        }
        if (a.where != null) waitForCue(a, sight) else if (words(a) != drawn) draw(a)
    }

    /** The player puts the cue ball somewhere: once it lies still, the shot starts from there. */
    private fun waitForCue(a: Advice, sight: Sight) {
        val now = read(a.scene.place, sight) ?: return
        if (0 !in now.balls) return
        val at = Pt(now.balls.x[0], now.balls.y[0])
        val was = cueAt
        cueAt = at
        if (was == null || hypot(was.x - at.x, was.y - at.y) > 0.8f) {
            cueSince = sight.time
            return
        }
        val from = a.scene.balls
        if (sight.time - cueSince > PUT_MS && (0 !in from || hypot(from.x[0] - at.x, from.y[0] - at.y) > 2)) {
            advice = null
            host.reset()
        }
    }

    // --- While the balls roll ---

    private fun followRoll(r: Roll, sight: Sight) {
        val a = advice ?: return host.reset()
        val frame = sight.frame ?: return
        val age = sight.time - r.startedAt
        val now = if (PoolDetector.isAt(frame, a.scene.place)) read(a.scene.place, sight) else null
        if (now == null) {
            // Something else is on the screen.
            if (sight.time - r.seenAt > GONE_MS) {
                roll = null
                advice = null
                host.reset()
            }
            return
        }
        r.seenAt = sight.time
        r.missing = if (0 in now.balls) 0 else r.missing + 1
        if (r.missing >= 3) r.scratch = true
        val before = r.balls
        r.balls = now.balls
        if (before == null || !isSame(before, now.balls, 0.8f)) r.stillSince = sight.time
        if (age < LONGEST_MS && (age < SHORTEST_MS || sight.time - r.stillSince < STOPPED_MS)) return
        roll = null
        advice = null
        finish(r, now.balls)
        host.reset()
    }

    private fun finish(r: Roll, balls: PoolBalls) {
        // Given up: nothing moved.
        if (isSame(r.before, balls, 1f)) return
        val after = balls.copy()
        // The game puts it back on the table for the other player.
        if (r.scratch) after.present = after.present and PoolRules.CUE.inv()
        val potted = r.before.present and after.present.inv()
        referee.onMyShot(after, r.ball)
        left = balls
        leftAt = SystemClock.uptimeMillis()
        goesOn = potted and PoolRules.BALLS != 0
        val aim = r.aim
        val power = r.power
        if (aim == null || power == null) {
            lastLesson = "force ou direction inconnue"
            return
        }
        host.later {
            learner.learn(PoolLesson(r.before, aim.angle, power, after))
            settings.edit().putString(LESSONS, learner.save()).apply()
            lastLesson = "%.0f %%, %.1f°, %d bille(s) rentrée(s)".format(power * 100, aim.angle * 180 / PI, Integer.bitCount(potted))
            Log.d(TAG, "pool: learned ${learner.physics}, doubt ${learner.doubt}")
        }
    }

    // --- Drawing ---

    private fun words(a: Advice): Words {
        val shot = a.shot
        val wanted = (shot.power * 100).roundToInt()
        val what = when (shot.kind) {
            PoolAdvice.Kind.BREAK -> "Casse"
            PoolAdvice.Kind.SAFETY -> if (shot.first > 0) "Défense : touche la ${shot.first}" else "Défense"
            PoolAdvice.Kind.POT -> "La ${shot.ball} dans la poche ${POCKETS[shot.pocket]}"
            PoolAdvice.Kind.BANK -> "La ${shot.ball} par la bande, ${POCKETS[shot.pocket]}"
            PoolAdvice.Kind.KICK -> "Bande d'abord, puis la ${shot.ball} ${POCKETS[shot.pocket]}"
            PoolAdvice.Kind.COMBO -> "La ${shot.first} pousse la ${shot.ball} ${POCKETS[shot.pocket]}"
            PoolAdvice.Kind.KISS -> "Par la ${shot.first}, puis la ${shot.ball} ${POCKETS[shot.pocket]}"
        }
        val chance = if (shot.ball > 0) " · ${(shot.chance * 100).roundToInt().coerceIn(1, 99)} % de chances" else ""
        val group = when (a.rules.mine) {
            PoolRules.SOLIDS -> "\nTes billes : les pleines"
            PoolRules.STRIPES -> "\nTes billes : les rayées"
            else -> ""
        }
        if (a.where != null) return Words("Pose la blanche dans le rond vert", "$what, force $wanted %$group", false)

        val current = aim
        val off = if (current == null) PI.toFloat() else turnBetween(current.angle, shot.angle)
        val pulled = pulls.lastOrNull()?.power ?: 0f
        val isAimed = abs(off) <= shot.tolerance.coerceIn(0.0012f, 0.006f)
        if (pulled > 0.03f) {
            val isStrong = abs(pulled - shot.power) <= (shot.power * 0.06f).coerceAtLeast(0.015f)
            val told = "Toi : ${(pulled * 100).roundToInt()} %, il faut $wanted %"
            return when {
                !isAimed -> Words(direction(shot, current, off), told, false)
                isStrong -> Words("Parfait, lâche !", "Force $wanted %", true)
                else -> Words(if (pulled < shot.power) "Descends encore la barre" else "Remonte un peu la barre", told, false)
            }
        }
        return when {
            isAimed -> Words("Parfait, tire !", "Baisse la barre jusqu'aux flèches : $wanted %$chance", true)
            abs(off) < 0.1f -> Words(direction(shot, current, off), "$what\nForce $wanted %$chance", false)
            current == null -> Words(what, "Force $wanted %$chance\nAllume la ligne de visée (icône œil)", false)
            else -> Words(what, "Force $wanted %$chance\nVise le rond bleu$group", false)
        }
    }

    /** Where the end of the line has to go on the screen. */
    private fun direction(shot: PoolAdvice, current: PoolAim?, off: Float): String {
        if (current == null) return "Vise le rond bleu"
        val dx = cos(shot.angle) - cos(current.angle)
        val dy = sin(shot.angle) - sin(current.angle)
        val way = if (abs(dx) > abs(dy)) (if (dx > 0) "à droite" else "à gauche") else if (dy > 0) "en bas" else "en haut"
        return (if (abs(off) < 0.015f) "Un tout petit peu " else "Un peu ") + "plus $way"
    }

    private fun draw(a: Advice) {
        val words = words(a)
        drawn = words
        drawnAt = SystemClock.uptimeMillis()
        val place = a.scene.place
        val balls = a.scene.balls
        val shot = a.shot
        fun at(p: Pt) = screen(place.toImage(p.x, p.y))
        val content = OverlayContent(
            title = words.title,
            subtitle = words.subtitle,
            textY = textY(place) * host.scale,
            good = words.good,
            pool = PoolDrawing(
                radius = PoolTable.RADIUS * place.unit * host.scale,
                cue = at(shot.cue),
                place = a.where?.let { at(it) },
                aimed = shot.before.drop(1).dropLast(1).map(::at) + at(shot.ghost),
                after = shot.after.map(::at),
                route = shot.route.map(::at),
                pocket = if (shot.ball > 0) PoolTable.pockets[shot.pocket].let { at(Pt(it.x, it.y)) } else null,
                power = if (a.where == null && a.scene.power != null) at(Pt(PoolPower.X, PoolPower.height(shot.power))) else null,
                good = words.good,
                known = if (host.debug) (0 until PoolTable.BALLS).filter { it in balls }.map { at(Pt(balls.x[it], balls.y[it])) to "$it" } else emptyList()
            ),
            notes = if (host.debug) notes() else emptyList()
        )
        host.ui { show(content) }
    }

    private fun notes(): List<String> {
        val p = learner.physics
        val rules = referee.rules
        return listOf(
            host.timing,
            "Dernier coup : $lastLesson",
            "%d coups regardés, doute %.1f : roule %.1f tables à fond, bande %.2f, suite %.1f, courbe %.2f".format(
                learner.count, learner.doubt, p.reach / PoolTable.HEIGHT, p.cushion, p.follow, p.curve
            ),
            "Jeu ${rules.mode}, " + when {
                rules.isOpen -> "table ouverte"
                rules.mine == PoolRules.SOLIDS -> "à moi les pleines"
                else -> "à moi les rayées"
            }
        )
    }

    private fun turnBetween(a: Float, b: Float): Float {
        var d = (b - a) % (2 * PI.toFloat())
        if (d > PI) d -= 2 * PI.toFloat()
        if (d < -PI) d += 2 * PI.toFloat()
        return d
    }

    /** Between the players and the messages of the game. */
    private fun textY(place: PoolPlace) = place.top - 143 * place.unit

    private companion object {
        const val TAG = "PlatoHelper"
        const val LESSONS = "lessons"
        val POCKETS = listOf("en haut à gauche", "en haut à droite", "au milieu à gauche", "au milieu à droite", "en bas à gauche", "en bas à droite")
        const val CHOOSE = "Touche une de tes billes\n(la noire si personne n'en a encore)"
        const val STILL_MS = 150L
        /** Longer than the header takes to follow a shot. */
        const val UNCLEAR_MS = 2500L
        /** After that long without a look, nobody knows whether something moved. One look can take a second on a slow phone. */
        const val FORGOTTEN_MS = 4000L
        /** How long the other player may take before their shot shows. */
        const val LATE_MS = 4000L
        const val THINK_MS = 700L
        /** In units of the table: the cue ball is where it has to be. */
        const val CLOSE = 12f
        /** Such a difference in the chance to win is not worth moving the cue ball. */
        const val AS_GOOD = 0.015f
        const val MOVES = 2
        const val WATCH_MS = 33L
        /** Without the white line for that long, it is turned off. */
        const val NO_LINE_MS = 1000L
        const val REDRAW_MS = 70L
        const val RELEASE_MS = 400L
        const val PUT_MS = 350L
        const val SHORTEST_MS = 900L
        const val STOPPED_MS = 500L
        const val LONGEST_MS = 20_000L
        const val GONE_MS = 3000L
    }
}
