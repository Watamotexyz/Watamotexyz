package com.watamote.plato

import android.content.Context
import android.graphics.PointF
import android.os.SystemClock
import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Pt
import com.watamote.plato.core.Turn

/** What the [Watcher] does for the games. Everything here runs on the worker's thread. */
interface Host {
    val context: Context
    val options: Options
    /** Screen pixels for one pixel of a [Frame]. */
    val scale: Float
    /** Also show what was recognized. */
    val debug: Boolean

    /** What is on the screen now. */
    fun grab(): Frame?
    /** The same for a part of it, which is much faster. */
    fun grab(area: Area): Frame?
    /** A part of it with every pixel of the screen: [scale] times more in each direction. */
    fun grabSharp(area: Area): Frame?
    /** The part of the frame within [radius] of a point. */
    fun around(center: Pt, radius: Float): Area
    fun ui(action: Overlay.() -> Unit)

    /** Shows the advice of [game], unless it [needsTurn] and mine ended while it was thinking. */
    fun present(game: Game, needsTurn: Boolean = true, action: () -> Unit)
    /** Clears our drawing and waits for my turn. */
    fun reset()
    /** Still my turn, but the game went on: looks at it again right away. */
    fun again()
    /** The game went on: forgets the failed attempts of this turn. */
    fun progress()

    /** Shows a text for a moment. [frameY] is a line of the [Frame]. */
    fun message(text: String, frameY: Float)
    /** The same, for a text that asks to touch our button. */
    fun askForTap(text: String, frameY: Float)
    /** Dims the screen until the user points at something, see [Game.onPointed]. */
    fun ask(game: Game, prompt: String)
}

/** One of the games that we know how to play. */
abstract class Game(protected val host: Host) {
    enum class Look { ABSENT, MOVING, STILL }

    /** Milliseconds between two calls to [follow]. */
    open val pace = 200L

    /** Is this game on screen, and did it stand still since the last look? */
    abstract fun look(frame: Frame, turn: Turn): Look

    /** It is not my turn any more. */
    open fun onTurnOver() = Unit

    /**
     * Looks for the best move on a clean image, then calls [Host.present].
     * @param askUser the user wants an answer, even if it is that nothing was recognized
     * @return false when another game is on screen
     */
    abstract fun study(frame: Frame, turn: Turn?, askUser: Boolean): Boolean

    /** Called again and again while the advice is on screen. */
    abstract fun follow()

    /** The same, for each new image; [shownAt] in nanoseconds. */
    open fun onImage(shownAt: Long) = Unit

    open fun onPointed(at: Pt) = Unit

    protected fun screen(p: Pt) = PointF(p.x * host.scale, p.y * host.scale)
}

/** A way to play a move, in screen pixels. */
sealed interface Gesture {
    /** One of these places, the first that can be touched. */
    class Touch(val places: List<PointF>) : Gesture
    class Slide(val from: PointF, val to: PointF) : Gesture
}

/** Notices that the board under our drawing is gone, even when it is my turn again in another game. */
class Presence {
    private var seen = false
    private var missing = 0

    fun start() {
        seen = false
        missing = 0
    }

    /** @param found whether the board was recognized this time */
    fun isGone(found: Boolean): Boolean {
        if (found) seen = true
        missing = if (found) 0 else missing + 1
        // Never recognized under our drawing, a missing board tells nothing.
        return seen && missing >= MISSING_LOOKS
    }

    private companion object {
        const val MISSING_LOOKS = 6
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
    val gaveUp get() = tries > MAX_TRIES

    fun newMove() {
        tries = 0
        lastAt = SystemClock.uptimeMillis()
    }

    /** The move was played. */
    fun onPlayed() {
        if (tries > 0) favorite = used
    }

    /**
     * Call it again and again until the move is played.
     * @param pause milliseconds to wait before the first try
     * @return true at the moment it gives up
     */
    fun play(pause: Long, gestures: List<Gesture>): Boolean {
        if (gaveUp || SystemClock.uptimeMillis() - lastAt < if (tries > 0) RETRY_MS else pause) return false
        lastAt = SystemClock.uptimeMillis()
        tries++
        if (gaveUp) return true
        used = (favorite + tries - 1) % gestures.size
        Log.d(TAG, "playing: try $tries, gesture $used")
        host.ui { play(gestures[used]) }
        return false
    }

    private companion object {
        const val TAG = "PlatoHelper"
        const val MAX_TRIES = 4
        /** Time to see that a gesture did something. */
        const val RETRY_MS = 2200L
    }
}
