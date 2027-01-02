package com.watamote.plato

import android.graphics.PointF
import com.watamote.plato.core.Area
import com.watamote.plato.core.FourAdvice
import com.watamote.plato.core.FourBoard
import com.watamote.plato.core.FourBrain
import com.watamote.plato.core.FourDetector
import com.watamote.plato.core.FourGrid
import com.watamote.plato.core.FourSolver
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo
import com.watamote.plato.core.Outlook
import com.watamote.plato.core.Turn

/** "Puissance 4". */
class FourGame(host: Host) : Game(host) {
    override val kind = GameKind.FOUR

    private val brain = FourBrain(host::later)
    private val presence = Presence()
    private val places = Memo<FourGrid?>()
    private val boards = Memo<FourBoard?>()
    private var grid: FourGrid? = null
    /** The pieces as they are now, and since when. */
    private var board: FourBoard? = null
    private var boardSince = 0L
    /** My turn started, but there was no way to tell the pieces so far. */
    private var troubleSince = 0L

    /** The one that [advice] is about. */
    private var shown: FourBoard? = null
    private var advice: FourAdvice? = null
    private var overSince = 0L

    override val area get() = grid?.let {
        Area(it.left.toInt(), it.top.toInt(), (it.left + it.width).toInt(), it.bottom.toInt())
    }

    override fun warmUp() = brain.warmUp()

    override fun placeForText(frame: Frame) = FourDetector.findGrid(frame, grid)?.let(::textY)

    override fun look(sight: Sight, asked: Boolean): Look {
        val turn = sight.turn
        if (turn == null) {
            board = null
            troubleSince = 0
            return Look.ABSENT
        }
        val frame = sight.frame ?: return Look.ABSENT
        val found = find(frame) ?: return Look.ABSENT
        grid = found
        val before = board
        val now = read(frame, found, turn)
        board = now
        if (now == null) {
            // For that long, it is not just a piece falling.
            if (troubleSince == 0L) troubleSince = sight.time
            else if (sight.time - troubleSince > TROUBLE_MS) {
                troubleSince = Long.MAX_VALUE
                host.message("Je n'arrive pas à lire les pions", textY(found))
            }
            return Look.MOVING
        }
        troubleSince = 0
        if (now != before) boardSince = sight.time
        // The header can be late: I just played, and they did not yet.
        val last = shown
        val isTheirs = last != null && now != last && now.theirs == last.theirs && now.mine and last.mine == last.mine
        val pause = when {
            isTheirs -> LATE_MS
            // The ring says that their last piece has landed.
            FourDetector.lastPiece(frame, found) != null -> 0
            // Their first one may be on its way.
            now.theirs == 0L -> EMPTY_MS
            else -> STILL_MS
        }
        return if (sight.time - boardSince >= pause) Look.READY else Look.MOVING
    }

    private fun find(frame: Frame) = places.of(frame, grid) { FourDetector.findGrid(frame, grid) }

    private fun read(frame: Frame, grid: FourGrid, turn: Turn) = boards.of(frame, grid, turn) { FourDetector.read(frame, grid, turn) }

    override fun think(asked: Boolean) {
        val now = board ?: return host.rest()
        val best = brain.advise(now, BUDGET_MS) ?: return host.rest()
        host.present(this) { show(now, best) }
    }

    private fun show(pieces: FourBoard, found: FourAdvice) {
        overSince = 0
        presence.start()
        shown = pieces
        advice = found
        draw(pieces, found)
        brain.expect(pieces, found)
    }

    private fun draw(pieces: FourBoard, a: FourAdvice) {
        val grid = grid ?: return
        val (title, detail) = describe(a)
        val content = OverlayContent(
            title = title, subtitle = detail,
            textY = textY(grid) * host.scale, good = a.outlook == Outlook.WIN,
            four = FourDrawing(
                landing = screen(grid.center(a.column, a.row)),
                cellRadius = grid.cellRadius * host.scale,
                gridTop = grid.top * host.scale,
                // When there is a line to block every other column loses: no need for crosses.
                avoid = if (a.blocks) emptyList() else a.avoid.map { grid.center(it, 0).x * host.scale },
                mine = if (host.debug) cells(grid, pieces.mine) else emptyList(),
                theirs = if (host.debug) cells(grid, pieces.theirs) else emptyList()
            ),
            notes = if (host.debug) listOf(host.timing) else emptyList()
        )
        host.ui { show(content) }
    }

    private fun textY(grid: FourGrid) = grid.bottom + 48f

    private fun describe(a: FourAdvice): Pair<String, String> {
        val title = when {
            a.movesToWin == 1 -> "Joue ici : tu gagnes !"
            a.blocks -> "Bloque ici !"
            a.movesToWin > 1 -> "Joue ici : gagné en ${a.movesToWin} coups"
            else -> "Joue ici"
        }
        val why = when {
            a.movesToWin == 1 -> ""
            a.outlook == Outlook.WIN && a.blocks -> " · il allait aligner 4, mais tu vas gagner"
            a.outlook == Outlook.WIN -> " · victoire assurée si tu suis mes coups"
            a.blocks -> " · sinon il aligne 4 pions"
            a.outlook == Outlook.DRAW -> " · égalité au pire"
            // He started and made no mistake so far.
            a.outlook == Outlook.LOSS -> " · il a l'avantage, voici le meilleur piège"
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

    override fun follow(sight: Sight) {
        if (advice == null) return host.reset()
        val turn = sight.turn
        if (turn == null) {
            if (overSince == 0L) overSince = sight.time
            if (sight.time - overSince >= OVER_MS) played()
            return
        }
        overSince = 0
        val frame = sight.frame ?: return
        val found = find(frame)
        val now = found?.let { read(frame, it, turn) }
        if (now != null && now != shown) return played()
        if (presence.isGone(found != null, sight.time)) host.reset()
    }

    private fun played() {
        advice = null
        host.reset()
    }

    private companion object {
        /** Rarely needed: only to be sure of the result, whatever the phone. */
        const val BUDGET_MS = 6000L
        const val TROUBLE_MS = 4000L
        const val STILL_MS = 80L
        const val EMPTY_MS = 200L
        const val LATE_MS = 4000L
        const val OVER_MS = 60L
    }
}
