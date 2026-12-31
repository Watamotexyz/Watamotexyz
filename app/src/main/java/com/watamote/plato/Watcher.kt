package com.watamote.plato

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import com.watamote.plato.core.Aim
import com.watamote.plato.core.AimReader
import com.watamote.plato.core.Ending
import com.watamote.plato.core.FourAdvice
import com.watamote.plato.core.FourBoard
import com.watamote.plato.core.FourDetector
import com.watamote.plato.core.FourGrid
import com.watamote.plato.core.FourSolver
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Outlook
import com.watamote.plato.core.Plan
import com.watamote.plato.core.PowerModel
import com.watamote.plato.core.Pt
import com.watamote.plato.core.Scene
import com.watamote.plato.core.SceneDetector
import com.watamote.plato.core.ShotPlanner
import com.watamote.plato.core.Turn
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Follows the game: when "À votre tour" shows up it recognizes the game, looks at it once without
 * our own drawing on it, and displays what to play until it is played.
 *
 * Everything here runs on [worker]'s thread, except the blocks given to [ui].
 */
class Watcher(
    context: Context,
    private val worker: Handler,
    private val capture: ScreenCapture,
    screenWidth: Int,
    private val ui: (Overlay.() -> Unit) -> Unit
) {
    private enum class Mode { WAITING, BUSY, GOLF, FOUR, ASK_BALL, ASK_HOLE }

    private class GolfShot(val scene: Scene, val plan: Plan, val percent: Float) {
        val angle = plan.shot.let { (a, b) -> atan2(b.y - a.y, b.x - a.x) }
    }

    private val scale = screenWidth / Frame.WORK_WIDTH.toFloat()
    private val settings = context.getSharedPreferences("golf", Context.MODE_PRIVATE)
    private val power = PowerModel.load(settings.getString("power", "").orEmpty())
    private val solver by lazy { FourSolver() }

    private var mode = Mode.WAITING
    /** How many looks in a row found my turn and nothing moving. */
    private var steady = 0
    private var goneStreak = 0
    private var attempts = 0
    private var debug = false

    // Golf
    private var badgeColor: Int? = null
    private var tappedColor: Int? = null
    private var ballHint: Pt? = null
    private var holeHint: Pt? = null
    private var course: BooleanArray? = null
    private var shown: GolfShot? = null
    private var onOwnTurn = false
    private var aim: Aim? = null
    private var aimSeenAt = 0L
    private var ballAt: Pt? = null
    /** The last shot really played, to learn how far the ball rolls. */
    private var played: Pair<Scene, Aim>? = null

    // 4 in a row
    private var board: FourBoard? = null

    private val tick = object : Runnable {
        override fun run() {
            worker.postDelayed(this, when (mode) {
                Mode.GOLF -> AIM_TICK_MS
                Mode.FOUR -> FOUR_TICK_MS
                else -> TICK_MS
            })
            guarded {
                when (mode) {
                    Mode.WAITING -> waitForTurn()
                    Mode.GOLF -> followShot()
                    Mode.FOUR -> followGrid()
                    else -> Unit
                }
            }
        }
    }

    fun start() {
        worker.post(tick)
    }

    fun onBubbleTap() {
        when (mode) {
            Mode.BUSY -> Unit
            Mode.ASK_BALL, Mode.ASK_HOLE -> reset()
            else -> analyze(askUser = true)
        }
    }

    fun onBubbleLongPress() {
        if (mode == Mode.BUSY) return
        debug = !debug
        analyze(askUser = true)
    }

    fun onScreenTap(x: Float, y: Float) {
        val point = Pt(x / scale, y / scale)
        when (mode) {
            Mode.ASK_BALL -> ballHint = point
            Mode.ASK_HOLE -> holeHint = point
            else -> return
        }
        analyze(askUser = true)
    }

    // --- Whose turn is it, and at which game? ---

    private fun waitForTurn() {
        val frame = capture.grab() ?: return
        val turn = SceneDetector.detectTurn(frame)
        if (turn == null) {
            steady = 0
            attempts = 0
            return
        }
        if (attempts >= MAX_ATTEMPTS) return

        val grid = FourDetector.findGrid(frame)
        val arena = if (grid == null) SceneDetector.findArena(frame) else null
        val still = when {
            grid != null -> {
                val before = board
                board = FourDetector.read(frame, grid, turn)
                board != null && board == before
            }
            arena != null -> {
                val before = ballAt
                ballAt = (tappedColor ?: turn.ballColor)?.let { SceneDetector.locateBall(frame, arena, it) }
                near(before, ballAt) && !SceneDetector.isAnnouncing(frame, arena)
            }
            else -> true
        }
        steady = if (still) steady + 1 else 1
        when {
            // Nothing known, but our own button may be hiding it: look once without it.
            grid == null && arena == null -> if (steady == 8) analyze(askUser = false)
            steady == 2 || steady % 8 == 0 -> analyze(askUser = false)
        }
    }

    private fun near(a: Pt?, b: Pt?) =
        a == null && b == null || a != null && b != null && hypot(a.x - b.x, a.y - b.y) < 1.5f

    /** Clears our drawing, waits for the screen to repaint, then looks at the clean game. */
    private fun analyze(askUser: Boolean) {
        mode = Mode.BUSY
        attempts++
        worker.removeCallbacks(hideMessage)
        ui {
            setTouchable(false)
            show(OverlayContent())
            setBubbleVisible(false)
        }
        worker.postDelayed({
            val frame = capture.grab()
            ui {
                setBubbleVisible(true)
                setBubbleState(BubbleView.State.THINKING)
            }
            val started = SystemClock.uptimeMillis()
            guarded {
                val turn = frame?.let { SceneDetector.detectTurn(it) }
                val grid = frame?.let { FourDetector.findGrid(it) }
                when {
                    frame == null -> reset()
                    grid != null -> solveFour(frame, grid, turn, askUser)
                    else -> solveGolf(frame, turn, askUser)
                }
            }
            Log.d(TAG, "analysis took ${SystemClock.uptimeMillis() - started} ms")
        }, SETTLE_MS)
    }

    private fun reset() {
        mode = Mode.WAITING
        steady = 0
        goneStreak = 0
        ballHint = null
        ui {
            setTouchable(false)
            setBubbleState(BubbleView.State.IDLE)
            show(OverlayContent())
        }
    }

    // --- 4 in a row ---

    private fun solveFour(frame: Frame, grid: FourGrid, turn: Turn?, askUser: Boolean) {
        val pieces = turn?.let { FourDetector.read(frame, grid, it) }
        if (pieces == null) {
            if (askUser) message(if (turn == null) "Ce n'est pas ton tour" else "Pions mal lus, réessaie", grid.bottom + 48f)
            else reset()
            return
        }
        val advice = solver.advise(pieces.mine, pieces.theirs, FOUR_BUDGET_MS) ?: return reset()
        // The game may have moved on while thinking. Images are delivered on this thread: let the
        // ones that arrived in the meantime through first.
        worker.post {
            guarded {
                val still = capture.grab()?.let { SceneDetector.detectTurn(it) } != null
                if (still) showAdvice(grid, pieces, advice) else reset()
            }
        }
    }

    private fun showAdvice(grid: FourGrid, pieces: FourBoard, advice: FourAdvice) {
        mode = Mode.FOUR
        goneStreak = 0
        board = pieces
        val (title, detail) = describe(advice)
        val content = OverlayContent(
            title = title, subtitle = detail, textY = (grid.bottom + 48f) * scale, good = advice.outlook == Outlook.WIN,
            four = FourDrawing(
                landing = screen(grid.center(advice.column, advice.row)),
                cellRadius = grid.cellRadius * scale,
                gridTop = grid.top * scale,
                // When there is a line to block every other column loses: no need for crosses.
                avoid = if (advice.blocks) emptyList() else advice.avoid.map { grid.center(it, 0).x * scale },
                mine = if (debug) cells(grid, pieces.mine) else emptyList(),
                theirs = if (debug) cells(grid, pieces.theirs) else emptyList()
            )
        )
        ui {
            setBubbleState(BubbleView.State.MY_TURN)
            show(content)
        }
    }

    private fun describe(a: FourAdvice): Pair<String, String> {
        val title = when {
            a.movesToWin == 1 -> "Joue ici : tu gagnes !"
            a.blocks -> "Bloque ici !"
            a.movesToWin > 1 -> "Joue ici : gagné en ${a.movesToWin} coups"
            a.outlook == Outlook.WIN -> "Joue ici : tu peux gagner"
            else -> "Joue ici"
        }
        val why = when {
            a.movesToWin == 1 -> ""
            a.blocks && a.outlook == Outlook.WIN -> " · il allait aligner 4, puis tu gagnes"
            a.blocks -> " · sinon il aligne 4 pions"
            a.outlook == Outlook.LOSS -> " · meilleure défense"
            a.avoid.isNotEmpty() -> " · pas sur les croix rouges"
            a.outlook == Outlook.WIN -> ""
            else -> " · meilleur coup"
        }
        return title to "Colonne ${a.column + 1}$why"
    }

    private fun cells(grid: FourGrid, pieces: Long): List<PointF> {
        val out = ArrayList<PointF>()
        for (c in 0 until FourSolver.COLUMNS) for (r in 0 until FourSolver.ROWS) {
            if (pieces and FourSolver.bit(c, r) != 0L) out.add(screen(grid.center(c, r)))
        }
        return out
    }

    private fun followGrid() {
        val frame = capture.grab() ?: return
        val turn = SceneDetector.detectTurn(frame)
        val now = if (turn == null) null else FourDetector.findGrid(frame)?.let { FourDetector.read(frame, it, turn) }
        val changed = now != null && now != board
        goneStreak = if (turn == null) goneStreak + 1 else 0
        if (changed || goneStreak >= 2) {
            attempts = 0
            reset()
        }
    }

    // --- Mini golf ---

    private fun solveGolf(frame: Frame, turn: Turn?, askUser: Boolean) {
        turn?.ballColor?.let { badgeColor = it }
        var scene = SceneDetector.detect(frame, badgeColor, ballHint, holeHint)
            ?: return if (askUser) message("Aucun jeu reconnu", frame.height * 0.8f) else reset()
        if (!askUser && SceneDetector.isAnnouncing(frame, scene.arena)) return reset()

        // A hole tapped on a previous map must not survive a map change.
        if (holeHint != null && isNewCourse(scene)) {
            holeHint = null
            scene = SceneDetector.detect(frame, badgeColor, ballHint, null) ?: return reset()
        }
        // A custom ball skin does not follow the badge color: fall back to the one tapped earlier.
        if (scene.ball == null && tappedColor != null) {
            scene = SceneDetector.detect(frame, tappedColor, null, holeHint) ?: return reset()
        }
        if (ballHint != null) tappedColor = scene.ballColor
        learn(scene)
        course = scene.walls

        val textY = textY(scene)
        if (scene.ball == null) {
            if (askUser) ask(Mode.ASK_BALL, "Touche ta balle")
            else message("Balle introuvable : touche le bouton +", textY)
            return
        }
        if (scene.holes.isEmpty()) {
            if (askUser) ask(Mode.ASK_HOLE, "Touche le trou")
            else message("Trou introuvable : touche le bouton +", textY)
            return
        }
        val started = SystemClock.uptimeMillis()
        val plan = ShotPlanner.plan(scene, power) ?: return message("Pas de tir trouvé", textY)
        Log.d(TAG, "planning took ${SystemClock.uptimeMillis() - started} ms")

        mode = Mode.GOLF
        goneStreak = 0
        attempts = 0
        ballHint = null
        onOwnTurn = turn != null
        aim = null
        shown = GolfShot(scene, plan, power.percentFor(scene.ground, plan.reach))
        ui { setBubbleState(BubbleView.State.MY_TURN) }
        presentShot()
    }

    private fun isNewCourse(scene: Scene): Boolean {
        val walls = course ?: return false
        return walls.size != scene.walls.size || walls.indices.count { walls[it] != scene.walls[it] } > walls.size / 100
    }

    /** Compares where the ball is now with the last shot, to correct the strength advice. */
    private fun learn(now: Scene) {
        val (before, shot) = played ?: return
        played = null
        val rest = now.ball ?: return
        if (isNewCourse(now)) return
        val rolled = ShotPlanner.rolled(before, shot.angle, rest, power.range(before.ground))
        if (rolled != null) {
            power.learn(before.ground, shot.percent, rolled)
        } else {
            val reach = power.reach(before.ground, shot.percent)
            power.learnBelt(ShotPlanner.belt(before, shot.angle, reach, rest) ?: return)
        }
        settings.edit().putString("power", power.save()).apply()
    }

    private fun followShot() {
        val frame = capture.grab() ?: return
        val golf = shown ?: return reset()
        val ball = golf.scene.ball ?: return reset()
        val color = golf.scene.ballColor
        val moved = color != null && !SceneDetector.isBallAt(frame, ball, color)
        val over = onOwnTurn && SceneDetector.detectTurn(frame) == null
        goneStreak = if (moved || over) goneStreak + 1 else 0
        if (goneStreak >= 2) {
            // The last arrow seen is the shot that was played.
            aim?.takeIf { moved && SystemClock.uptimeMillis() - aimSeenAt < 1500 }?.let { played = golf.scene to it }
            attempts = 0
            return reset()
        }
        if (moved) return

        val before = aim
        val now = AimReader.read(frame, ball)
        if (now != null) {
            aim = now
            aimSeenAt = SystemClock.uptimeMillis()
        } else if (before != null && SystemClock.uptimeMillis() - aimSeenAt > 1000) {
            aim = null // the player gave up this one
        }
        if (aim != before) presentShot()
    }

    private fun presentShot() {
        val golf = shown ?: return
        val (scene, plan) = golf.scene to golf.plan
        val ball = scene.ball ?: return
        val wanted = golf.percent.roundToInt()
        val current = aim
        val aligned = current != null && abs(current.percent - golf.percent) <= 3f &&
            abs(turnBetween(current.angle, golf.angle)) <= 1f * PI.toFloat() / 180

        val what = when {
            plan.ending == Ending.PORTAL -> "portail"
            plan.ending == Ending.HOLE -> "dans le trou"
            plan.bounces > 1 -> "${plan.bounces} rebonds"
            plan.bounces == 1 -> "1 rebond"
            else -> "approche"
        }
        val length = AimReader.tipDistance(golf.percent)
        val content = OverlayContent(
            title = if (aligned) "Parfait, lâche !" else "Force $wanted % · $what",
            subtitle = when {
                aligned -> "Force $wanted %"
                current != null -> "Toi : ${current.percent.roundToInt()} %"
                else -> "Pointe de la flèche blanche dans le rond"
            },
            textY = textY(scene) * scale,
            good = aligned,
            golf = GolfDrawing(
                ball = screen(ball),
                ballRadius = scene.ballRadius * scale,
                target = screen(Pt(ball.x + length * cos(golf.angle), ball.y + length * sin(golf.angle))),
                aligned = aligned,
                shot = plan.shot.map(::screen),
                stops = plan.ending == Ending.STOP,
                next = plan.next.map(::screen)
            ),
            debug = if (debug) debugBitmap(scene) else null,
            debugScale = scale
        )
        ui { show(content) }
    }

    private fun turnBetween(a: Float, b: Float): Float {
        val d = a - b
        return atan2(sin(d), cos(d))
    }

    /** Above the course: the hand that aims does not hide it. */
    private fun textY(scene: Scene) = scene.arena.minY - 44f

    private fun debugBitmap(scene: Scene): Bitmap {
        val pixels = IntArray(scene.width * scene.height) {
            when {
                scene.walls[it] -> Color.argb(120, 255, 0, 255)
                scene.obstacles[it] -> Color.argb(130, 255, 0, 0)
                scene.water[it] -> Color.argb(100, 0, 0, 160)
                scene.carpets[it].toInt() != 0 -> Color.argb(90, 255, 160, 0)
                else -> Color.TRANSPARENT
            }
        }
        return Bitmap.createBitmap(pixels, scene.width, scene.height, Bitmap.Config.ARGB_8888)
    }

    // --- Messages ---

    private fun screen(p: Pt) = PointF(p.x * scale, p.y * scale)

    private fun message(text: String, frameY: Float) {
        reset()
        steady = 3 // leave the message readable before the next attempt
        ui { show(OverlayContent(title = text, textY = frameY * scale)) }
        worker.postDelayed(hideMessage, MESSAGE_MS)
    }

    private val hideMessage = Runnable { if (mode == Mode.WAITING) ui { show(OverlayContent()) } }

    private fun ask(question: Mode, prompt: String) {
        mode = question
        ui {
            show(OverlayContent(prompt = prompt))
            setTouchable(true)
        }
    }

    /** A bad frame must not take the whole overlay down in the middle of a game. */
    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: RuntimeException) {
            Log.e(TAG, "analysis failed", e)
            reset()
        }
    }

    private companion object {
        const val TAG = "PlatoHelper"
        const val TICK_MS = 400L
        const val AIM_TICK_MS = 130L
        const val FOUR_TICK_MS = 200L
        const val SETTLE_MS = 350L
        const val MESSAGE_MS = 4000L
        const val FOUR_BUDGET_MS = 2000L
        /** Per turn, so that a screen we cannot read does not make the button blink forever. */
        const val MAX_ATTEMPTS = 5
    }
}
