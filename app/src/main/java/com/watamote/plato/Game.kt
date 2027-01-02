package com.watamote.plato

import android.content.Context
import android.graphics.PointF
import android.os.SystemClock
import com.watamote.plato.core.Area
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Pt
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

    /**
     * Shows the advice of [game], unless it [needsTurn] and mine ended while it was thinking, or something
     * else happened: then the screen is not [isStill] the same.
     */
    fun present(game: Game, needsTurn: Boolean = true, isStill: (Sight) -> Boolean = { true }, action: () -> Unit)
    /** The advice on screen is over, and [game] already knows enough to think about the next one. */
    fun again(game: Game)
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

/** The screen at some moment. Each part is only read when it is needed, and stays the same [Frame] until it changes. */
class Sight(private val capture: ScreenCapture) {
    /** In milliseconds, like [SystemClock.uptimeMillis]. */
    val time = SystemClock.uptimeMillis()
    /** See [ScreenCapture.turn]. */
    val turn: Turn? by lazy(NONE) { capture.turn(time) }
    val frame: Frame? by lazy(NONE) { capture.grab() }
    /** How many lines the [frame] has. */
    val height get() = capture.reduction.height

    /** A part of the [frame], which is much faster. */
    fun part(area: Area): Frame? = capture.grab(area)

    /** The same with every pixel of the screen. */
    fun sharp(area: Area): Frame? = capture.grabSharp(area)
}

/** How many threads can think at the same time without slowing down the game. */
internal val THREADS = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 4)

/** One of the games that we know how to play. */
abstract class Game(protected val host: Host) {
    enum class Look {
        /** Another game is on screen, or there is nothing to do. */
        ABSENT,
        /** This game is on screen, and nothing has to be done yet: there is no need to look for another one. */
        IDLE,
        /** Something is moving, or not clear yet. */
        MOVING,
        /** Everything is there to [think]. */
        READY
    }

    abstract val kind: GameKind

    /** Whether the players play one after the other. */
    open val hasTurns get() = true

    /** At least that many milliseconds between two calls to [follow]. */
    open val pace = 50L

    /** Whether [look] is right even before our drawing has gone from the screen. */
    open val seesThrough get() = false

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

    /** Whether there is another advice than the one on screen: a long press on our button asks for it. */
    open val canSkip get() = false

    open fun skip() = Unit

    /** Before the first game, on another thread: nothing is slower than what was never done. */
    open fun warmUp() = Unit

    /** When everything stops. */
    open fun close() = Unit

    protected fun screen(p: Pt) = PointF(p.x * host.scale, p.y * host.scale)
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
