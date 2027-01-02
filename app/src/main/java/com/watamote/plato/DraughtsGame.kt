package com.watamote.plato

import android.os.SystemClock
import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.BoardCover
import com.watamote.plato.core.ChessDetector
import com.watamote.plato.core.ChessGrid
import com.watamote.plato.core.DraughtsAdvice
import com.watamote.plato.core.DraughtsBoard
import com.watamote.plato.core.DraughtsBrain
import com.watamote.plato.core.DraughtsDetector
import com.watamote.plato.core.DraughtsTracker
import com.watamote.plato.core.Frame

/** "Dames", on 8 x 8 or 10 x 10 squares. */
class DraughtsGame(host: Host) : BoardGame(host) {
    override val kind = GameKind.DRAUGHTS

    private val brain = DraughtsBrain(THREADS, host::later)
    private val tracker = DraughtsTracker()
    private var unreadSince = 0L
    private var place = ChessGrid(0f, 0f, 1f, 8)

    /** What is on screen now: the board and the best move there. */
    private var shown: DraughtsBoard? = null
    private var advice: DraughtsAdvice? = null

    override val version get() = tracker.version

    override fun warmUp() = brain.warmUp()

    override fun find(frame: Frame) = DraughtsDetector.find(frame)

    override fun isThere(sight: Sight, grid: ChessGrid) = board(sight, grid)?.let { ChessDetector.isThere(it, place) } == true

    override fun isMyTurn(frame: Frame, grid: ChessGrid, end: Int) = DraughtsDetector.isMyTurn(frame, grid, end)

    /** The part of the frame around a board; then that is at this [place] in there. */
    private fun board(sight: Sight, g: ChessGrid): Frame? {
        val area = Area(0, (g.top - 2).toInt(), Frame.WORK_WIDTH, (g.bottom + 3).toInt())
        place = g.from(0, area.top)
        return sight.part(area)
    }

    override fun see(sight: Sight, grid: ChessGrid, isMyTurn: Boolean, covers: List<BoardCover>): State {
        val frame = board(sight, grid) ?: return State.MOVING
        val now = DraughtsDetector.read(frame, place, covers)
        if (now == null) {
            // Something large moves over the board, or this is not draughts any more.
            if (unreadSince == 0L) unreadSince = sight.time
            return if (sight.time - unreadSince < UNREAD_MS) State.MOVING else State.OTHER
        }
        unreadSince = 0
        return when (tracker.see(now, isMyTurn, sight.time)) {
            DraughtsTracker.State.MINE -> State.MINE
            DraughtsTracker.State.THEIRS -> State.THEIRS
            DraughtsTracker.State.MOVING -> State.MOVING
        }
    }

    override fun expect() {
        tracker.board?.let { brain.expect(it, tracker.past.toList()) }
    }

    override fun think(asked: Boolean) {
        val board = tracker.board ?: return host.rest()
        val version = version
        val done = tracker.done
        val left = host.grabSharp(Area(0, 0, Frame.WORK_WIDTH, HEADER))?.let { ChessDetector.clock(it, it.width, isRight) }
        val best = brain.advise(board, tracker.past.toList(), tracker.going, DraughtsBrain.millis(left)) ?: return host.rest()
        Log.d(TAG, "draughts: clock $left, ${name(best.move.from)} ${best.move.path.map(::name)} ${best.score} at depth ${best.depth}\n$board")
        host.present(this, needsTurn = false, isStill(version)) { show(board, best, done, version) }
    }

    /** One more jump of the move that we showed: the rest stays the best. */
    override fun goOn(): Boolean {
        val board = tracker.board ?: return false
        val best = advice ?: return false
        if (board != shown || tracker.done == 0 || best.move !in tracker.going) return false
        show(board, best, tracker.done, version)
        return true
    }

    /** @param done how many jumps of this move were played already */
    private fun show(board: DraughtsBoard, a: DraughtsAdvice, done: Int, version: Int) {
        val grid = grid ?: return host.reset()
        shown = board
        advice = a
        val rules = board.rules
        fun cell(square: Int) = rules.row(square) * rules.size + rules.column(square)
        // What is left of the move.
        val way = (listOf(a.move.from) + a.move.path).drop(done)
        val (title, detail) = describe(board, a)
        show(grid, way.map(::cell), version, SystemClock.uptimeMillis()) { from, to, stops ->
            OverlayContent(
                title = title, subtitle = detail, textY = textY(grid) * host.scale,
                good = a.winsIn > 0 || a.gain > 0 || a.score >= WINNING,
                pick = PickDrawing(
                    from, to, grid.pitch * 0.12f * host.scale, stops = stops,
                    known = if (host.debug) (0 until rules.squares).filter { board[it] != 0 }
                        .map { PickDrawing.Known(place(grid, cell(it)), listOf("D", "P", "", "p", "d")[2 - board[it]]) } else emptyList(),
                    onBoard = true
                ),
                notes = if (host.debug) listOf(host.timing, "${a.score}, profondeur ${a.depth}") else emptyList()
            )
        }
        brain.expect(board.after(a.move), tracker.past.toList())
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

    override fun close() = brain.stop()

    private companion object {
        const val TAG = "PlatoHelper"
        /** Lines of the frame above the board that tell who plays and how much time is left. */
        const val HEADER = 84
        const val UNREAD_MS = 400L
        /** In hundredths of a man. */
        const val EVEN = 50
        const val WINNING = 250
    }
}
