package com.watamote.plato

import android.content.Context
import android.graphics.PointF
import android.os.SystemClock
import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Pt
import com.watamote.plato.core.SceneDetector
import com.watamote.plato.core.Turn
import kotlin.LazyThreadSafetyMode.NONE

/** What the [Watcher] does for the games. Everything here runs on the worker's thread. */
interface Host {
    val context: Context
    val options: Options
    /** Screen pixels for one pixel of a [Frame]. */
    val scale: Float
    /** Also show what was recognized. */
    val debug: Boolean
    /** How long the last answer took, to show it with [debug]. */
    val timing: String

    /** What is on the screen now. */
    fun grab(): Frame?
    /** The same for a part of it, which is much faster. */
    fun grab(area: Area): Frame?
    /** A part of it with every pixel of the screen: [scale] times more in each direction. */
    fun grabSharp(area: Area): Frame?
    /** The part of the frame within [radius] of a point. */
    fun around(center: Pt, radius: Float): Area
    fun ui(action: Overlay.() -> Unit)
    /** Runs something on another thread, one thing at a time, without slowing down the game. */
    fun later(task: () -> Unit)

    /** Shows the advice of [game], unless it [needsTurn] and mine ended while it was thinking. */
    fun present(game: Game, needsTurn: Boolean = true, action: () -> Unit)
    /** Clears our drawing and looks at the screen again. */
    fun reset()
    /** The same, when the user asks for it: they get an answer in any case. */
    fun recompute()
    /** Nothing to say about this one: waits until something changes. */
    fun rest()

    /** Shows a text for a moment. [frameY] is a line of the [Frame]. */
    fun message(text: String, frameY: Float)
    /** The same, for a text that asks to touch our button. */
    fun askForTap(text: String, frameY: Float)
    /** Dims the screen until the user points at something, see [Game.onPointed]. */
    fun ask(game: Game, prompt: String)
}

/** The screen at some moment. Each part is only read when it is needed. */
class Sight(private val capture: ScreenCapture) {
    /** In milliseconds, like [SystemClock.uptimeMillis]. */
    val time = SystemClock.uptimeMillis()
    /** "À votre tour" in the header, that most games have. */
    val turn: Turn? by lazy(NONE) { capture.grab(capture.header)?.let { SceneDetector.detectTurn(it, it.height) } }
    val frame: Frame? by lazy(NONE) { capture.grab() }

    /** A part of the [frame], with every pixel of the screen. */
    fun sharp(area: Area): Frame? = capture.grabSharp(area)
}

/** One of the games that we know how to play. */
abstract class Game(protected val host: Host) {
    enum class Look {
        /** Another game is on screen, or there is nothing to do. */
        ABSENT,
        /** Something is moving, or not clear yet. */
        MOVING,
        /** Everything is there to [think]. */
        READY
    }

    /** At least that many milliseconds between two calls to [follow]. */
    open val pace = 90L

    /** The part of the frame that our button must not hide, as far as the last [look] knows. */
    abstract val area: Area?

    /**
     * Called again and again while nothing of ours is drawn on the game.
     * @param asked the user wants an answer, even when it is not my turn
     */
    abstract fun look(sight: Sight, asked: Boolean): Look

    /** Works out what to do about what the last [look] saw, then calls [Host.present], or another function like it. */
    abstract fun think(asked: Boolean)

    /** Called again and again while the advice is on screen. */
    abstract fun follow(sight: Sight)

    /** The same, for each new image; [shownAt] in nanoseconds. */
    open fun onImage(shownAt: Long) = Unit

    /** Where to write that it is not my turn; null when another game is on screen. */
    abstract fun placeForText(frame: Frame): Float?

    open fun onPointed(at: Pt) = Unit

    /** What only this game adds to the menu of the round button. Main thread. */
    open fun choices(): List<MenuView.Item> = emptyList()

    /** Whether a tap on our button asks for another advice instead of the menu. */
    open val canSkip get() = false

    open fun skip() = Unit

    /** Before the first game, on another thread: nothing is slower than what was never done. */
    open fun warmUp() = Unit

    protected fun screen(p: Pt) = PointF(p.x * host.scale, p.y * host.scale)
}

/** A way to play a move, in screen pixels. */
sealed interface Gesture {
    /** One of these places, the first that can be touched. */
    class Touch(val places: List<PointF>, val millis: Long = 80L) : Gesture
    class Slide(val from: PointF, val to: PointF) : Gesture
    /** Through all these points, without lifting the finger. */
    class Path(val points: List<PointF>, val millis: Long) : Gesture
}

/** Notices that the board under our drawing is gone, even when it is my turn again in another game. */
class Presence {
    private var seen = false
    private var missingSince = 0L

    fun start() {
        seen = false
        missingSince = 0
    }

    /**
     * @param found whether the board was recognized this time
     * @param time in milliseconds
     */
    fun isGone(found: Boolean, time: Long): Boolean {
        if (found) seen = true
        if (found) missingSince = 0 else if (missingSince == 0L) missingSince = time
        // Never recognized under our drawing, a missing board tells nothing.
        return seen && missingSince != 0L && time - missingSince > MISSING_MS
    }

    private companion object {
        const val MISSING_MS = 1000L
    }
}

/** Plays instead of the user. When nothing happens, tries again another way. */
class Hands(private val host: Host) {
    private var tries = 0
    private var lastAt = 0L
    /** The gesture that worked the last time, to start with it. */
    private var favorite = 0
    private var used = 0

    /** Turned on by the user, and possible on this phone. */
    val ready get() = host.options.playsAlone && Hand.isReady(host.context)
    /** To tell the user, or null. */
    val trouble get() = Hand.trouble(host.context, host.options)
    val gaveUp get() = tries > MAX_TRIES
    private var movedAt = 0L

    /** To say what happened when that did not work. */
    val report get() = "J'ai touché ${minOf(tries, MAX_TRIES)} fois, Plato n'a pas réagi"

    /**
     * The board cannot be recognized under our own drawing, as with some skins. It is still my turn, so that it
     * is the one that the advice is for.
     */
    val canPlayBlind get() = ready && SystemClock.uptimeMillis() - movedAt > BLIND_MS

    fun newMove() {
        tries = 0
        lastAt = SystemClock.uptimeMillis()
        movedAt = lastAt
    }

    /** The move was played. */
    fun onPlayed() {
        if (tries > 0) favorite = used
    }

    /**
     * Call it again and again until the move is played.
     * @param pause milliseconds to wait before the first try
     * @return true at the moment it did not work often enough to say so
     */
    fun play(pause: Long, gestures: List<Gesture>): Boolean {
        // Never stops for good: the same board can also be the start of another game.
        val wait = if (gaveUp) LATER_MS else if (tries > 0) RETRY_MS else pause
        if (SystemClock.uptimeMillis() - lastAt < wait) return false
        lastAt = SystemClock.uptimeMillis()
        tries++
        if (tries == MAX_TRIES + 1) return true
        used = (favorite + tries - 1) % gestures.size
        Log.d(TAG, "playing: try $tries, gesture $used")
        host.ui { play(gestures[used]) }
        return false
    }

    private companion object {
        const val TAG = "PlatoHelper"
        const val MAX_TRIES = 6
        const val BLIND_MS = 1500L
        /** Time to see that a gesture did something. */
        const val RETRY_MS = 1800L
        const val LATER_MS = 5000L
    }
}
