package com.watamote.plato

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Pt
import com.watamote.plato.core.Rehearsal

/**
 * Follows what happens in Plato. It looks at the screen every time something changes there: as soon
 * as a [Game] has all that it needs, it can think, then show what to play until it is played.
 *
 * Everything here runs on [worker]'s thread, except the blocks given to [ui] and [later].
 */
class Watcher(
    override val context: Context,
    override val options: Options,
    private val worker: Handler,
    private val capture: ScreenCapture,
    screenWidth: Int,
    private val onMain: (Overlay.() -> Unit) -> Unit,
    private val inBackground: (() -> Unit) -> Unit
) : Host {
    private enum class Mode { WAITING, THINKING, PLAYING, ASKING }

    override val scale = screenWidth / Frame.WORK_WIDTH.toFloat()
    override var debug = false
        private set
    override var timing = ""
        private set

    private val games = listOf(
        FourGame(this), BoxGame(this), GolfGame(this), WordGame(this), BankrollGame(this), OchoGame(this), DominoGame(this), ChessGame(this), DraughtsGame(this),
        PoolGame(this), SpellGame(this), BayGame(this), BowlingGame(this)
    )
    /** The one on screen, or the last one that was: the others are looked for after it. */
    @Volatile private var game: Game = games[0]
    @Volatile private var mode = Mode.WAITING
    /** The panel hides a part of the game: nothing is done until it is closed. */
    private var isPaused = false
    /** Nothing to say until something changes on the screen. */
    private var isResting = false
    private var hasMessage = false
    /** We asked the user to touch the button: that is not for the panel. */
    private var expectsTap = false
    /** Something was changed in the panel, that the advice on screen does not know. */
    private var hasNewSettings = false

    // Times are those of SystemClock.uptimeMillis, or 0.
    private var lastLook = 0L
    private var nextLook = Long.MAX_VALUE
    private var gameSeenAt = 0L
    private var turnSince = 0L
    private var thinkingSince = 0L
    /** The user wants an answer: by then they get one, even if it is that there is none. */
    private var askedUntil = 0L
    /** What we changed on the screen shows on the images from then on. */
    private var cleanAt = 0L
    private var changes = 0

    /** Where our button is, in the frame. */
    private var button = Area(0, 0, 0, 0)
    private var buttonHiddenAt = 0L
    /** When the user left it over a game, until we looked under it. */
    private var buttonMovedAt = 0L
    /** Looked under the button already, this turn. */
    private var hasPeeked = false
    private var isLeftOver = false

    private val look = Runnable {
        nextLook = Long.MAX_VALUE
        if (!isPaused) guarded {
            when {
                mode == Mode.WAITING -> waitForGame()
                mode != Mode.PLAYING -> Unit
                !isOn(game) -> reset()
                hasNewSettings -> reset()
                else -> game.follow(Sight(capture))
            }
        }
        lastLook = SystemClock.uptimeMillis()
        // No image comes while nothing moves, but some games also wait for time to pass.
        lookAt(lastLook + IDLE_MS)
    }

    private fun isOn(game: Game) = options.isOn(game.kind)

    private fun lookAt(time: Long) {
        if (time >= nextLook) return
        nextLook = time
        worker.removeCallbacks(look)
        worker.postAtTime(look, time)
    }

    fun start() {
        capture.onImage = ::onImage
        worker.post(look)
        // One by one: what a game asks for in the meantime comes in between. Mini golf takes the longest.
        val on = games.filter(::isOn).sortedBy { it.kind == GameKind.GOLF }
        for (g in on) later {
            rehearse(g.kind)
            g.warmUp()
        }
        for (g in on) later { rehearse(g.kind) }
    }

    private fun rehearse(kind: GameKind) {
        // A real game needs the phone for itself.
        if (mode != Mode.WAITING) return
        val name = kind.name.lowercase()
        val picture = Rehearsal.picture(name).use { BitmapFactory.decodeStream(it) }
        val pixels = IntArray(picture.width * picture.height)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        val started = SystemClock.uptimeMillis()
        val isRead = Rehearsal.read(name, Frame(picture.width, picture.height, pixels))
        Log.d(TAG, "rehearsal: $name ${if (isRead) "" else "not "}read in ${SystemClock.uptimeMillis() - started} ms")
    }

    fun close() = games.forEach { it.close() }

    private fun onImage(shownAt: Long) {
        if (isPaused) return
        if (mode == Mode.PLAYING) guarded { game.onImage(shownAt) }
        val isAwake = SystemClock.uptimeMillis() - gameSeenAt < AWAKE_MS
        lookAt(lastLook + if (mode == Mode.PLAYING) game.pace else if (isAwake) PACE_MS else SLOW_PACE_MS)
    }

    // --- What the user touches ---

    fun onBubbleTap() {
        when {
            mode == Mode.ASKING -> reset()
            expectsTap -> recompute()
            else -> showPanel()
        }
    }

    private fun showPanel() {
        val isPlaying = mode == Mode.PLAYING
        val state = PanelView.State(
            playing = if (isPlaying) game.kind else null, canSkip = isPlaying && game.canSkip, showsDetection = debug
        )
        ui { showPanel(state) }
    }

    fun onPanel(isOpen: Boolean) {
        isPaused = isOpen
        if (!isOpen) lookAt(0)
    }

    fun onAction(action: PanelView.Action) {
        when (action) {
            PanelView.Action.RECOMPUTE -> recompute()
            PanelView.Action.SKIP -> skip()
            PanelView.Action.SWITCH_DETECTION -> {
                debug = !debug
                hasNewSettings = true
            }
            PanelView.Action.SETTINGS -> hasNewSettings = true
            PanelView.Action.STOP -> Unit // for the service
        }
    }

    private fun skip() {
        if (mode == Mode.PLAYING && game.canSkip) guarded { game.skip() }
    }

    fun onButtonMoved(on: RectF) {
        button = Area((on.left / scale).toInt(), (on.top / scale).toInt(), (on.right / scale).toInt() + 1, (on.bottom / scale).toInt() + 1)
        buttonMovedAt = if (button.top < capture.reduction.height * 4 / 5) SystemClock.uptimeMillis() else 0
    }

    /** Faster than through the panel. */
    fun onBubbleLongPress() = skip()

    override fun recompute() {
        if (mode == Mode.THINKING) return
        askedUntil = SystemClock.uptimeMillis() + ASKED_MS
        reset()
    }

    fun onScreenTap(x: Float, y: Float) {
        if (mode != Mode.ASKING) return
        game.onPointed(Pt(x / scale, y / scale))
        recompute()
    }

    // --- Is there something to do in a game? ---

    private fun waitForGame() {
        val now = SystemClock.uptimeMillis()
        val isClean = now >= cleanAt
        if (!isClean && (!game.seesThrough || !isOn(game) || buttonHiddenAt != 0L && hides(game.area))) return lookAt(cleanAt)
        if (buttonHiddenAt != 0L && now - buttonHiddenAt > HIDDEN_MS) showButton()
        val sight = Sight(capture)
        if (sight.turn == null) {
            turnSince = 0
            hasPeeked = false
        } else if (turnSince == 0L) turnSince = now

        for (candidate in if (isClean) listOf(game) + (games - game) else listOf(game)) {
            if (!isOn(candidate)) continue
            when (candidate.look(sight, askedUntil != 0L)) {
                Game.Look.ABSENT -> {
                    if (candidate == game) isResting = false
                    continue
                }
                Game.Look.IDLE -> isResting = false
                Game.Look.MOVING -> {
                    isResting = false
                    lookAt(now + AGAIN_MS)
                }
                Game.Look.READY -> if (!isResting) when {
                    hasMessage || isUnderButton(candidate.area) -> clear(candidate.area)
                    else -> {
                        game = candidate
                        // Some games cannot be recognized at all with our button over them.
                        if (isLeftOver && hides(candidate.area)) ui { bringButtonHome() }
                        isLeftOver = false
                        think()
                    }
                }
            }
            game = candidate
            gameSeenAt = now
            return checkAsked(sight)
        }
        if (!isClean) return lookAt(cleanAt)
        // Did the user leave our button over the game?
        if (turnSince != 0L && !hasPeeked && now - turnSince > PEEK_MS && button.top < capture.reduction.height * 4 / 5) {
            hasPeeked = true
            clear(null)
        } else if (turnSince == 0L && buttonMovedAt != 0L && now - buttonMovedAt > PEEK_MS) {
            buttonMovedAt = 0
            isLeftOver = true
            clear(null)
        }
        checkAsked(sight)
    }

    private fun checkAsked(sight: Sight) {
        if (mode != Mode.WAITING || askedUntil == 0L || sight.time < askedUntil) return
        askedUntil = 0
        val frame = sight.frame ?: return
        val (found, place) = games.firstNotNullOfOrNull { game -> game.placeForText(frame)?.let { game to it } } ?: (null to 0f)
        when {
            found == null -> message("Aucun jeu reconnu", frame.height * 0.8f)
            !isOn(found) -> message("Aide désactivée : ${found.kind.title}", place)
            sight.turn == null && found.hasTurns -> message("Ce n'est pas ton tour", place)
            else -> message("Je n'arrive pas à lire le jeu", place)
        }
    }

    private fun isUnderButton(area: Area?) = buttonHiddenAt == 0L && hides(area)

    private fun hides(area: Area?) = area != null &&
        button.left < area.right && button.right > area.left && button.top < area.bottom && button.bottom > area.top

    /** Takes away what we show over this part of the screen, or all of it, to look once more. */
    private fun clear(area: Area?) {
        hasMessage = false
        val hides = area == null || isUnderButton(area)
        if (hides) buttonHiddenAt = SystemClock.uptimeMillis()
        change {
            show(OverlayContent())
            if (hides) setBubbleVisible(false)
        }
    }

    private fun showButton() {
        if (buttonHiddenAt == 0L) return
        buttonHiddenAt = 0
        isLeftOver = false
        ui { setBubbleVisible(true) }
    }

    private fun think() {
        mode = Mode.THINKING
        thinkingSince = SystemClock.uptimeMillis()
        val asked = askedUntil != 0L
        askedUntil = 0
        expectsTap = false
        hasNewSettings = false
        showButton()
        ui { setBubbleState(BubbleView.State.THINKING) }
        game.think(asked)
    }

    /** Changes our windows, and waits until that shows on the images before looking again. */
    private fun change(action: Overlay.() -> Unit) {
        val mine = ++changes
        cleanAt = SystemClock.uptimeMillis() + LONGEST_CHANGE_MS
        ui {
            action()
            whenShown {
                worker.post {
                    if (mine != changes) return@post
                    cleanAt = SystemClock.uptimeMillis() + DELIVERY_MS
                    lookAt(cleanAt)
                }
            }
        }
    }

    // --- For the games ---

    override fun grab() = capture.grab()

    override fun grab(area: Area) = capture.grab(area)

    override fun grabSharp(area: Area) = capture.grabSharp(area)

    override fun around(center: Pt, radius: Float) = capture.reduction.around(center, radius)

    override fun ui(action: Overlay.() -> Unit) = onMain(action)

    override fun later(task: () -> Unit) = inBackground {
        try {
            task()
        } catch (e: RuntimeException) {
            Log.e(TAG, "failed in the background", e)
        }
    }

    override fun present(game: Game, needsTurn: Boolean, isStill: (Sight) -> Boolean, action: () -> Unit) {
        val took = SystemClock.uptimeMillis() - thinkingSince
        timing = (if (turnSince == 0L) "" else "Vu en ${thinkingSince - turnSince} ms, ") + "réfléchi en $took ms"
        Log.d(TAG, "answer: $timing")
        if (took < QUICK_MS) return play(game, action)
        // The game may have moved on while thinking. Images are delivered on this thread: let the
        // ones that arrived in the meantime through first.
        worker.post {
            guarded {
                if (mode != Mode.THINKING) return@guarded
                val sight = Sight(capture)
                if (needsTurn && sight.turn == null || !isStill(sight)) reset() else play(game, action)
            }
        }
    }

    private fun play(game: Game, action: () -> Unit) {
        mode = Mode.PLAYING
        this.game = game
        hasMessage = false
        turnSince = 0
        ui { setBubbleState(BubbleView.State.MY_TURN) }
        action()
    }

    override fun again(game: Game) {
        this.game = game
        // What is wrong now must not stay until the next one is ready.
        ui { show(OverlayContent()) }
        turnSince = SystemClock.uptimeMillis()
        think()
    }

    override fun reset() {
        mode = Mode.WAITING
        isResting = false
        hasMessage = false
        change {
            setTouchable(false)
            setBubbleState(BubbleView.State.IDLE)
            show(OverlayContent())
        }
    }

    override fun rest() {
        reset()
        isResting = true
    }

    override fun message(text: String, frameY: Float) {
        mode = Mode.WAITING
        isResting = true
        hasMessage = true
        askedUntil = 0
        ui {
            setTouchable(false)
            setBubbleState(BubbleView.State.IDLE)
            show(OverlayContent(title = text, textY = frameY * scale))
        }
        worker.removeCallbacks(hideMessage)
        worker.postDelayed(hideMessage, MESSAGE_MS)
    }

    override fun askForTap(text: String, frameY: Float) {
        message(text, frameY)
        expectsTap = true
    }

    private val hideMessage = Runnable {
        if (hasMessage) change { show(OverlayContent()) }
        hasMessage = false
    }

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
            rest()
        }
    }

    private companion object {
        const val TAG = "PlatoHelper"
        /** Between two looks while the screen changes: when a game was there not long ago, and otherwise. */
        const val PACE_MS = 25L
        const val SLOW_PACE_MS = 80L
        const val AWAKE_MS = 120_000L
        /** While it does not change. */
        const val IDLE_MS = 250L
        /** To see that something does not move any more. */
        const val AGAIN_MS = 25L
        const val PEEK_MS = 1000L
        const val HIDDEN_MS = 700L
        const val ASKED_MS = 1500L
        /** For the system to draw what we changed, then for the image to come. */
        const val LONGEST_CHANGE_MS = 1000L
        const val DELIVERY_MS = 40L
        /** After so little time, the game cannot have moved on. */
        const val QUICK_MS = 60L
        const val MESSAGE_MS = 4000L
    }
}
