package com.watamote.plato

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Pt
import com.watamote.plato.core.SceneDetector
import com.watamote.plato.ui.MainActivity

/**
 * Follows what happens in Plato: when "À votre tour" shows up it recognizes the game, looks at it
 * once without our own drawing on it, and lets that [Game] show what to play until it is played.
 *
 * Everything here runs on [worker]'s thread, except the blocks given to [ui].
 */
class Watcher(
    override val context: Context,
    override val options: Options,
    private val worker: Handler,
    private val capture: ScreenCapture,
    screenWidth: Int,
    private val onMain: (Overlay.() -> Unit) -> Unit
) : Host {
    private enum class Mode { WAITING, BUSY, PLAYING, ASKING }

    override val scale = screenWidth / Frame.WORK_WIDTH.toFloat()
    override var debug = false
        private set

    private val games = listOf(FourGame(this), BoxGame(this), GolfGame(this))
    /** The one being played or asking something. */
    private var game: Game? = null

    private var mode = Mode.WAITING
    /** How many looks in a row found my turn and nothing moving. */
    private var steady = 0
    private var attempts = 0
    /** We asked the user to touch the button: that is not for the menu. */
    private var expectsTap = false
    /** The menu hides a part of the game: nothing is done until it is closed. */
    private var isPaused = false

    private val tick = object : Runnable {
        override fun run() {
            val playing = game.takeIf { mode == Mode.PLAYING }
            worker.postDelayed(this, playing?.pace ?: TICK_MS)
            if (!isPaused) guarded {
                if (playing != null) playing.follow() else if (mode == Mode.WAITING) waitForTurn()
            }
        }
    }

    fun start() {
        capture.onImage = { shownAt -> if (mode == Mode.PLAYING && !isPaused) guarded { game?.onImage(shownAt) } }
        worker.post(tick)
    }

    // --- What the user touches ---

    fun onBubbleTap() {
        when {
            mode == Mode.ASKING -> reset()
            expectsTap -> recompute()
            else -> {
                val alone = options.playsAlone
                val items = listOf(
                    MenuView.Item("Jouer tout seul : " + if (alone) "OUI" else "NON", alone, ::switchPlaysAlone),
                    MenuView.Item("Recalculer") { worker.post(::recompute) },
                    MenuView.Item(if (debug) "Cacher la détection" else "Voir ce qui est détecté", debug) {
                        worker.post(::onBubbleLongPress)
                    }
                )
                ui { showMenu(items) }
            }
        }
    }

    fun onMenu(isOpen: Boolean) {
        isPaused = isOpen
    }

    fun onBubbleLongPress() {
        if (mode == Mode.BUSY) return
        debug = !debug
        analyze(askUser = true)
    }

    private fun recompute() {
        if (mode != Mode.BUSY) analyze(askUser = true)
    }

    /** Main thread. */
    private fun switchPlaysAlone() {
        val alone = !options.playsAlone
        options.playsAlone = alone
        ui { setPlaysAlone(alone) }
        if (alone && !TouchService.isAllowed(context)) MainActivity.askForTouches(context)
        // The advice on screen says who is going to play.
        worker.post { if (mode == Mode.PLAYING) recompute() }
    }

    fun onScreenTap(x: Float, y: Float) {
        if (mode != Mode.ASKING) return
        game?.onPointed(Pt(x / scale, y / scale))
        analyze(askUser = true)
    }

    // --- Whose turn is it, and at which game? ---

    private fun waitForTurn() {
        val frame = capture.grab() ?: return
        val turn = SceneDetector.detectTurn(frame)
        if (turn == null) {
            steady = 0
            attempts = 0
            games.forEach { it.onTurnOver() }
            return
        }
        if (attempts >= MAX_ATTEMPTS) return

        var look = Game.Look.ABSENT
        for (game in games) {
            look = game.look(frame, turn)
            if (look != Game.Look.ABSENT) break
        }
        steady = if (look == Game.Look.MOVING) 1 else steady + 1
        val ready = when (look) {
            Game.Look.MOVING -> false
            // Nothing known, but our own button may be hiding it: look once without it.
            Game.Look.ABSENT -> steady == 8
            Game.Look.STILL -> steady == 2 || steady % 8 == 0
        }
        if (ready) analyze(askUser = false)
    }

    /** Clears our drawing, waits for the screen to repaint, then looks at the clean game. */
    private fun analyze(askUser: Boolean) {
        mode = Mode.BUSY
        attempts++
        expectsTap = false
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
                when {
                    frame == null -> reset()
                    games.any { it.study(frame, turn, askUser) } -> Unit
                    askUser -> message("Aucun jeu reconnu", frame.height * 0.8f)
                    else -> reset()
                }
            }
            Log.d(TAG, "analysis took ${SystemClock.uptimeMillis() - started} ms")
        }, SETTLE_MS)
    }

    // --- For the games ---

    override fun grab() = capture.grab()

    override fun grab(area: Area) = capture.grab(area)

    override fun grabSharp(area: Area) = capture.grabSharp(area)

    override fun around(center: Pt, radius: Float) = capture.reduction.around(center, radius)

    override fun ui(action: Overlay.() -> Unit) = onMain(action)

    override fun present(game: Game, needsTurn: Boolean, action: () -> Unit) {
        // The game may have moved on while thinking. Images are delivered on this thread: let the
        // ones that arrived in the meantime through first.
        worker.post {
            guarded {
                if (needsTurn && capture.grab()?.let { SceneDetector.detectTurn(it) } == null) return@guarded reset()
                mode = Mode.PLAYING
                this.game = game
                ui { setBubbleState(BubbleView.State.MY_TURN) }
                action()
            }
        }
    }

    override fun reset() {
        mode = Mode.WAITING
        steady = 0
        ui {
            setTouchable(false)
            setBubbleState(BubbleView.State.IDLE)
            show(OverlayContent())
        }
    }

    override fun again() {
        if (attempts < MAX_ATTEMPTS) analyze(askUser = false) else reset()
    }

    override fun progress() {
        attempts = 0
    }

    override fun message(text: String, frameY: Float) {
        reset()
        steady = 3 // leave the message readable before the next attempt
        ui { show(OverlayContent(title = text, textY = frameY * scale)) }
        worker.postDelayed(hideMessage, MESSAGE_MS)
    }

    override fun askForTap(text: String, frameY: Float) {
        message(text, frameY)
        expectsTap = true
    }

    private val hideMessage = Runnable { if (mode == Mode.WAITING) ui { show(OverlayContent()) } }

    override fun ask(game: Game, prompt: String) {
        mode = Mode.ASKING
        this.game = game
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
        const val SETTLE_MS = 350L
        const val MESSAGE_MS = 4000L
        /** Per turn, so that a screen we cannot read does not make the button blink forever. */
        const val MAX_ATTEMPTS = 5
    }
}
