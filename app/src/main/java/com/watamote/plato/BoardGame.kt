package com.watamote.plato

import android.graphics.RectF
import android.util.TypedValue
import com.watamote.plato.core.Area
import com.watamote.plato.core.BoardCover
import com.watamote.plato.core.ChessDetector
import com.watamote.plato.core.ChessGrid
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo

/**
 * Chess and draughts. The board is read again and again, also while our advice is drawn on it: as soon as a
 * move is played the advice goes away, and as soon as the other one has answered, the next one is there.
 */
abstract class BoardGame(host: Host) : Game(host) {
    protected enum class State {
        /** Something moves, or it is not clear yet whose turn it is. */
        MOVING,
        THEIRS,
        MINE,
        /** The pieces cannot be read. */
        LOST,
        /** These are the pieces of another game, that is played on the same board. */
        OTHER
    }

    /** Where the board is, in the frame. */
    protected var grid: ChessGrid? = null
        private set
    /** On which side of the header I am. */
    protected var isRight = true
        private set
    /** How many lines the header is lower than usual. */
    protected var lower = 0
        private set
    private var isMyTurn = false
    private val places = Memo<ChessGrid?>()
    private val presence = Presence()
    private var lookedAt = 0L
    private var overSince = 0L
    /** The [version] when it was my turn for the last time, as far as the screen says. */
    private var turnVersion = -1
    private var wasMyTurn = false

    /** The [version] that the advice on screen is for. */
    private var shown = -1
    /** What our drawing hides, and what the last one may still hide on an image that comes late. */
    private var cover: BoardCover? = null
    private var oldCover: BoardCover? = null
    private var coveredUntil = 0L

    override val pace = 30L
    override val seesThrough get() = true
    override val area get() = grid?.let { Area(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }

    protected abstract fun find(frame: Frame): ChessGrid?
    /** Whether the board still is at this place. */
    protected abstract fun isThere(sight: Sight, grid: ChessGrid): Boolean
    /**
     * Also written under the board: a notification can hide the header.
     * @param end the first line of [frame] that does not count any more
     */
    protected abstract fun isMyTurn(frame: Frame, grid: ChessGrid, end: Int): Boolean
    /** Reads the pieces, and follows the game. */
    protected abstract fun see(sight: Sight, grid: ChessGrid, isMyTurn: Boolean, covers: List<BoardCover>): State
    /** Changes with every move that [see] understands. */
    protected abstract val version: Int
    /** Thinks about what the other one may play. */
    protected abstract fun expect()
    /** A part of the move on screen was played: shows the rest of it. False when there is something else to think about. */
    protected open fun goOn() = false
    /** The pieces cannot be read. */
    protected open fun onLost(grid: ChessGrid) = Unit

    override fun placeForText(frame: Frame) = search(frame)?.let(::textY)

    protected fun textY(g: ChessGrid) = g.bottom + 78f

    /** Where the players and their clocks are. */
    protected val header get() = Area(0, 0, Frame.WORK_WIDTH, (HEADER + lower).coerceAtLeast(1))

    /** Most of the time it is where it was: then a part of the screen is enough. */
    private fun locate(sight: Sight): ChessGrid? {
        grid?.let { if (isThere(sight, it)) return it }
        return sight.frame?.let(::search)
    }

    private fun search(frame: Frame) = places.of(frame) { find(frame) }

    override fun look(sight: Sight, asked: Boolean): Look {
        // Nothing of ours is on the board any more, or not for long.
        if (cover != null) hide(null, sight.time)
        // What they play is worth seeing at once, to think about the answer.
        if (sight.turn == null && !asked) {
            if (grid == null && sight.time - lookedAt < SEARCH_MS) return Look.ABSENT
            if (grid != null && sight.time - lookedAt < THEIR_TURN_MS) return Look.IDLE
        }
        lookedAt = sight.time
        val found = locate(sight)
        grid = found
        if (found == null) return Look.ABSENT
        return when (watch(sight, found)) {
            State.MINE -> Look.READY
            State.THEIRS -> {
                expect()
                Look.IDLE
            }
            State.MOVING, null -> if (isMyTurn) Look.MOVING else Look.IDLE
            State.LOST -> {
                if (isMyTurn) onLost(found)
                if (isMyTurn) Look.MOVING else Look.IDLE
            }
            State.OTHER -> {
                grid = null
                Look.ABSENT
            }
        }
    }

    /** Null while the user looks at the earlier moves. */
    private fun watch(sight: Sight, found: ChessGrid): State? {
        sight.turn?.let {
            isRight = it.x > Frame.WORK_WIDTH / 2
            lower = ChessDetector.lowerHeader(it)
        }
        isMyTurn = sight.turn != null
        val area = ChessDetector.under(found, sight.height)
        if (area.height > 2 * ChessDetector.BESIDE) {
            val under = sight.part(area) ?: return null
            val place = found.from(0, area.top)
            val end = area.height - ChessDetector.BESIDE
            if (!isMyTurn) isMyTurn = isMyTurn(under, place, end)
            if (!ChessDetector.isLive(under, place, end)) return null
        }
        val state = see(sight, found, isMyTurn, covers(sight.time))
        if (isMyTurn) turnVersion = version
        // The pieces can tell that it is my turn before the screen says so, but not when it says that it is over.
        else if (state == State.MINE && turnVersion == version) return State.THEIRS
        return state
    }

    private fun covers(time: Long): List<BoardCover> {
        if (time > coveredUntil) oldCover = null
        val now = cover
        val old = oldCover
        return if (now == null) listOfNotNull(old) else if (old == null) listOf(now) else listOf(now, old)
    }

    /** What is drawn from now on. */
    private fun hide(new: BoardCover?, time: Long) {
        cover?.let {
            oldCover = it
            coveredUntil = time + LATE_MS
        }
        cover = new
    }

    /** Whether the board on the screen is the one that was thought about: for [Host.present]. */
    protected fun isStill(version: Int): (Sight) -> Boolean = still@{ sight ->
        val found = locate(sight) ?: return@still false
        val state = watch(sight, found)
        this.version == version && state != State.THEIRS
    }

    /**
     * Shows an advice for this board.
     * @param way where the piece goes, from square to square: row by row from the top left
     * @param version the one that was thought about
     */
    protected fun show(grid: ChessGrid, way: List<Int>, version: Int, time: Long, content: (RectF, RectF, List<RectF>) -> OverlayContent) {
        if (shown != version || cover == null) presence.start()
        shown = version
        overSince = 0
        wasMyTurn = isMyTurn
        val sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, host.context.resources.displayMetrics)
        hide(BoardCover.of(grid.size, way, sp / (grid.pitch * host.scale)), time)
        val places = way.map { place(grid, it) }
        val made = content(places.first(), places.last(), places.drop(1).dropLast(1))
        host.ui { show(made) }
    }

    /** @param square row by row from the top left */
    protected fun place(g: ChessGrid, square: Int): RectF {
        val x = (g.left + square % g.size * g.pitch) * host.scale
        val y = (g.top + square / g.size * g.pitch) * host.scale
        val size = g.pitch * host.scale
        return RectF(x, y, x + size, y + size)
    }

    override fun follow(sight: Sight) {
        val found = locate(sight)
        if (presence.isGone(found != null, sight.time)) return host.reset()
        found ?: return
        if (found !== grid) return host.reset()
        val state = watch(sight, found)
        // They can answer so fast that the header does not change for long enough to be seen: the pieces tell.
        if (version != shown) {
            if (state != State.MINE) host.reset() else if (!goOn()) host.again(this)
            return
        }
        if (state == State.OTHER) return host.reset()
        if (isMyTurn) {
            wasMyTurn = true
            overSince = 0
            return
        }
        if (overSince == 0L) overSince = sight.time
        if (sight.time - overSince >= if (wasMyTurn) OVER_MS else LATEST_TURN_MS) host.reset()
    }

    private companion object {
        /** Lines of the frame that tell who plays and how much time is left. */
        const val HEADER = 84
        const val SEARCH_MS = 200L
        const val THEIR_TURN_MS = 40L
        const val OVER_MS = 60L
        /** The screen says by then that it is my turn. */
        const val LATEST_TURN_MS = 1500L
        /** By then, every image shows what was changed on the screen. */
        const val LATE_MS = 500L
    }
}
