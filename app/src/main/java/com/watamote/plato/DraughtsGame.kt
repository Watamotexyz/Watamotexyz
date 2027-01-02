package com.watamote.plato

import android.graphics.RectF
import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.ChessDetector
import com.watamote.plato.core.ChessGrid
import com.watamote.plato.core.DraughtsAdvice
import com.watamote.plato.core.DraughtsBoard
import com.watamote.plato.core.DraughtsBrain
import com.watamote.plato.core.DraughtsDetector
import com.watamote.plato.core.DraughtsRules
import com.watamote.plato.core.DraughtsSight
import com.watamote.plato.core.DraughtsTracker
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo
import kotlin.math.hypot

/** "Dames", on 8 x 8 or 10 x 10 squares. */
class DraughtsGame(host: Host) : Game(host) {
    override val kind = GameKind.DRAUGHTS

    private val brain = DraughtsBrain(THREADS, host::later)
    private val tracker = DraughtsTracker()
    private val places = Memo<ChessGrid?>()
    private val sights = Memo<DraughtsSight?>()
    private val presence = Presence()
    private var grid: ChessGrid? = null
    private var isMyTurn = false
    private var isRight = true
    private var lookedAt = 0L

    /** What is on screen now: the board, the best move there, and how many jumps of it are done. */
    private var shown: DraughtsBoard? = null
    private var advice: DraughtsAdvice? = null
    private var done = 0
    /** Squares that our drawing hides. */
    private var hidden = emptySet<Int>()
    private var overSince = 0L
    private var changedSince = 0L

    override val pace = 40L

    override val area get() = grid?.let { Area(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }

    override fun warmUp() = brain.warmUp()

    override fun placeForText(frame: Frame) = find(frame)?.let(::textY)

    private fun textY(g: ChessGrid) = g.bottom + 78f

    private fun find(frame: Frame) = places.of(frame, grid) { DraughtsDetector.find(frame, grid) }

    override fun look(sight: Sight, asked: Boolean): Look {
        // What they play is worth seeing at once, to think about the answer.
        if (sight.turn == null && !asked && sight.time - lookedAt < if (grid == null) SEARCH_MS else THEIR_TURN_MS) return Look.ABSENT
        lookedAt = sight.time
        val frame = sight.frame ?: return Look.ABSENT
        val found = find(frame)
        grid = found
        if (found == null) return Look.ABSENT
        // A notification can hide the header.
        isMyTurn = sight.turn != null || DraughtsDetector.isMyTurn(frame, found)
        sight.turn?.let { isRight = it.x > frame.width / 2 }
        val waiting = if (isMyTurn) Look.MOVING else Look.ABSENT
        // The user looks at the earlier moves.
        if (!ChessDetector.isLive(frame, found)) return waiting
        val now = sights.of(frame, found) { DraughtsDetector.read(frame, found) } ?: return waiting
        return when (tracker.see(now, isMyTurn, sight.time)) {
            DraughtsTracker.State.MINE -> Look.READY
            DraughtsTracker.State.THEIRS -> {
                tracker.board?.let { brain.expect(it, tracker.past) }
                Look.ABSENT
            }
            DraughtsTracker.State.MOVING -> waiting
        }
    }

    override fun think(asked: Boolean) {
        val board = tracker.board ?: return host.rest()
        val left = host.grabSharp(Area(0, 0, Frame.WORK_WIDTH, HEADER))?.let { ChessDetector.clock(it, it.width, isRight) }
        val best = brain.advise(board, tracker.past.toList(), tracker.going, DraughtsBrain.millis(left)) ?: return host.rest()
        Log.d(TAG, "draughts: clock $left, ${name(best.move.from)} ${best.move.path.map(::name)} ${best.score} at depth ${best.depth}\n$board")
        host.present(this, needsTurn = false) { show(board, best, tracker.done) }
    }

    private fun show(board: DraughtsBoard, a: DraughtsAdvice, done: Int) {
        val grid = grid ?: return host.reset()
        overSince = 0
        changedSince = 0
        presence.start()
        shown = board
        advice = a
        this.done = done
        draw(grid, board, a)
        brain.expect(board.after(a.move), tracker.past.toList())
    }

    private fun draw(grid: ChessGrid, board: DraughtsBoard, a: DraughtsAdvice) {
        val rules = board.rules
        // What is left of the move.
        val way = (listOf(a.move.from) + a.move.path).drop(done)
        hidden = (0 until rules.squares).filterTo(HashSet()) { s -> way.zipWithNext().any { (from, to) -> isCrossed(rules, from, to, s) } }
        val (title, detail) = describe(board, a)
        val content = OverlayContent(
            title = title, subtitle = detail, textY = textY(grid) * host.scale,
            good = a.winsIn > 0 || a.gain > 0 || a.score >= WINNING,
            pick = PickDrawing(
                place(grid, rules, way.first()), place(grid, rules, way.last()), grid.pitch * 0.12f * host.scale,
                stops = way.drop(1).dropLast(1).map { place(grid, rules, it) },
                known = if (host.debug) (0 until rules.squares).filter { board[it] != 0 }
                    .map { PickDrawing.Known(place(grid, rules, it), listOf("D", "P", "", "p", "d")[2 - board[it]]) } else emptyList(),
                onBoard = true
            ),
            notes = if (host.debug) listOf(host.timing, "${a.score}, profondeur ${a.depth}") else emptyList()
        )
        host.ui { show(content) }
    }

    private fun place(g: ChessGrid, rules: DraughtsRules, square: Int): RectF {
        val x = (g.left + rules.column(square) * g.pitch) * host.scale
        val y = (g.top + rules.row(square) * g.pitch) * host.scale
        val size = g.pitch * host.scale
        return RectF(x, y, x + size, y + size)
    }

    /** Whether the arrow goes over this square. */
    private fun isCrossed(rules: DraughtsRules, from: Int, to: Int, square: Int): Boolean {
        val x = (rules.column(to) - rules.column(from)).toFloat()
        val y = (rules.row(to) - rules.row(from)).toFloat()
        val px = rules.column(square) - rules.column(from)
        val py = rules.row(square) - rules.row(from)
        val along = ((px * x + py * y) / (x * x + y * y)).coerceIn(0f, 1f)
        return hypot(px - along * x, py - along * y) < 0.8f
    }

    private fun name(square: Int) = (shown?.rules ?: tracker.board!!.rules).let { "${'a' + it.column(square)}${it.size - it.row(square)}" }

    private fun describe(board: DraughtsBoard, a: DraughtsAdvice): Pair<String, String> {
        val count = a.move.count
        val becomesKing = board[a.move.from] == 1 && board.after(a.move)[a.move.to] == 2
        val title = when {
            a.winsIn == 1 -> "Joue ici : tu gagnes !"
            count > 1 -> "Prends $count pièces"
            count == 1 -> "Prends cette pièce"
            becomesKing -> "Va à dame"
            a.trap > 0 -> "Piège !"
            else -> "Joue ici"
        }
        val why = when {
            a.winsIn == 1 -> "Partie finie"
            a.winsIn > 1 -> "Victoire assurée en ${a.winsIn} coups"
            a.trap > 0 -> "S'il prend, tu en reprends ${a.trap}"
            a.gain > 0 -> if (a.gain == 1) "Tu gagnes une pièce" else "Tu gagnes ${a.gain} pièces"
            a.score >= WINNING -> "Position gagnante"
            a.score >= EVEN -> "Tu as l'avantage"
            a.score > -EVEN -> "Meilleur coup"
            else -> "Meilleure défense"
        }
        val path = (listOf(a.move.from) + a.move.path).joinToString(" → ", transform = ::name)
        return title to if (count > 2) "$count sauts · $why" else "$path · $why"
    }

    override fun follow(sight: Sight) {
        val best = advice ?: return host.reset()
        val board = shown ?: return host.reset()
        val frame = sight.frame ?: return
        val found = find(frame)
        if (presence.isGone(found != null, sight.time)) return host.reset()
        found ?: return
        if (sight.turn == null && !DraughtsDetector.isMyTurn(frame, found)) {
            if (overSince == 0L) overSince = sight.time
            if (sight.time - overSince >= OVER_MS) played()
            return
        }
        overSince = 0
        val now = sights.of(frame, found) { DraughtsDetector.read(frame, found) } ?: return
        if (now.rules != board.rules) return played()
        // One more jump of the same move: the rest stays there.
        val way = listOf(best.move.from) + best.move.path
        val at = (done + 1 until way.size - 1).firstOrNull { now.squares[way[it]] != 0 && way[it] !in now.unclear && now.squares[way[done]] == 0 }
        if (at != null) {
            done = at
            changedSince = 0
            return draw(found, board, best)
        }
        val hasChanged = (0 until board.rules.squares).any {
            it !in hidden && it !in now.unclear && (now.squares[it] != 0) != (board[it] != 0) && best.move.taken ushr it and 1L == 0L && it != best.move.from
        }
        if (!hasChanged) changedSince = 0
        else if (changedSince == 0L) changedSince = sight.time
        else if (sight.time - changedSince >= CHANGED_MS) played()
    }

    private fun played() {
        advice = null
        host.reset()
    }

    override fun close() = brain.stop()

    private companion object {
        const val TAG = "PlatoHelper"
        /** Lines of the frame above the board that tell who plays and how much time is left. */
        const val HEADER = 84
        const val SEARCH_MS = 200L
        const val THEIR_TURN_MS = 60L
        const val OVER_MS = 60L
        const val CHANGED_MS = 200L
        /** In hundredths of a man. */
        const val EVEN = 50
        const val WINNING = 250
    }
}
