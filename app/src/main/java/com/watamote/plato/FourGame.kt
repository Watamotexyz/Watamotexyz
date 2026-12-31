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
import com.watamote.plato.core.Outlook
import com.watamote.plato.core.Pt

/** "Puissance 4". */
class FourGame(host: Host) : Game(host) {
    private val brain = FourBrain(host::later)
    private val hands = Hands(host)
    private val presence = Presence()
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
        val found = FourDetector.findGrid(frame, grid) ?: return Look.ABSENT
        grid = found
        val before = board
        val now = FourDetector.read(frame, found, turn)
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
        val pause = when {
            // The ring says that their last piece has landed.
            FourDetector.lastPiece(frame, found) != null -> 0
            // Their first one may be on its way.
            now.theirs == 0L -> EMPTY_MS
            else -> STILL_MS
        }
        return if (sight.time - boardSince >= pause) Look.READY else Look.MOVING
    }

    override fun think(asked: Boolean) {
        val now = board ?: return host.rest()
        val best = brain.advise(now, BUDGET_MS) ?: return host.rest()
        host.present(this) { show(now, best) }
    }

    private fun show(pieces: FourBoard, found: FourAdvice) {
        // The same board again: what was tried did not work, keep counting.
        if (pieces != shown || advice == null) hands.newMove()
        overSince = 0
        presence.start()
        shown = pieces
        advice = found
        draw(pieces, found)
        brain.expect(pieces, found)
    }

    private fun draw(pieces: FourBoard, a: FourAdvice) {
        val grid = grid ?: return
        val trouble = hands.trouble
        val (title, detail) = describe(a, hands.ready && !hands.gaveUp)
        val content = OverlayContent(
            title = title,
            subtitle = when {
                trouble != null -> trouble
                hands.ready && hands.gaveUp -> "${hands.report} : joue colonne ${a.column + 1}"
                else -> detail
            },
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

    private fun describe(a: FourAdvice, alone: Boolean): Pair<String, String> {
        val title = when {
            a.movesToWin == 1 -> if (alone) "Je joue ici : gagné !" else "Joue ici : tu gagnes !"
            a.blocks -> if (alone) "Je bloque ici" else "Bloque ici !"
            alone -> "Je joue ici"
            a.movesToWin > 1 -> "Joue ici : gagné en ${a.movesToWin} coups"
            else -> "Joue ici"
        }
        val why = when {
            a.movesToWin == 1 -> ""
            a.outlook == Outlook.WIN && a.blocks -> " · il allait aligner 4, mais tu vas gagner"
            a.outlook == Outlook.WIN && alone -> if (a.movesToWin > 1) " · gagné en ${a.movesToWin} coups" else " · victoire assurée"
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
        val a = advice ?: return host.reset()
        val turn = sight.turn
        if (turn == null) {
            if (overSince == 0L) overSince = sight.time
            if (sight.time - overSince >= OVER_MS) played()
            return
        }
        overSince = 0
        val frame = sight.frame ?: return
        val found = FourDetector.findGrid(frame, grid)
        val now = found?.let { FourDetector.read(frame, it, turn) }
        if (now != null && now != shown) return played()
        if (presence.isGone(found != null, sight.time)) return host.reset()
        if (!hands.ready || now == null && !hands.canPlayBlind) return
        val board = found ?: grid ?: return
        // The ring around the opponent's piece says that it has landed; do not wait for it forever.
        val landed = now == null || now.theirs == 0L || FourDetector.lastPiece(frame, board) != null
        val top = FourSolver.ROWS - 1
        fun touch(millis: Long, vararg rows: Int) = Gesture.Touch(rows.map { screen(board.center(a.column, it)) }, millis)
        // Where the piece will land, longer at the top of the column, or dropped from above it.
        val above = board.center(a.column, top).let { screen(Pt(it.x, it.y - board.cellRadius * 2.5f)) }
        val ways = listOf(touch(80, a.row, top, 0), touch(300, top, a.row, 0), Gesture.Slide(above, screen(board.center(a.column, a.row))))
        if (hands.play(if (landed) READ_MS else LANDING_MS, ways)) draw(shown ?: return, a)
    }

    private fun played() {
        hands.onPlayed()
        advice = null
        host.reset()
    }

    private companion object {
        /** Rarely needed: only to be sure of the result, whatever the phone. */
        const val BUDGET_MS = 6000L
        const val TROUBLE_MS = 4000L
        const val STILL_MS = 120L
        const val EMPTY_MS = 300L
        const val OVER_MS = 100L
        /** Playing alone: time left to see the advice, and to let a piece land. */
        const val READ_MS = 350L
        const val LANDING_MS = 3000L
    }
}
