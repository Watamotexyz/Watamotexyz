package com.watamote.plato

import android.graphics.PointF
import com.watamote.plato.core.FourAdvice
import com.watamote.plato.core.FourBoard
import com.watamote.plato.core.FourDetector
import com.watamote.plato.core.FourGrid
import com.watamote.plato.core.FourSolver
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Outlook
import com.watamote.plato.core.SceneDetector
import com.watamote.plato.core.Turn

/** "Puissance 4". */
class FourGame(host: Host) : Game(host) {
    private val solver by lazy { FourSolver() }
    private val hands = Hands(host)
    private val presence = Presence()
    private var board: FourBoard? = null
    private var advice: FourAdvice? = null
    /** How many looks in a row found my turn but no way to tell the pieces. */
    private var unreadable = 0
    private var goneStreak = 0

    override fun look(frame: Frame, turn: Turn): Look {
        val grid = FourDetector.findGrid(frame) ?: return Look.ABSENT
        val before = board
        board = FourDetector.read(frame, grid, turn)
        unreadable = if (board == null) unreadable + 1 else 0
        // Unreadable for that long, it is not just a piece falling.
        return if (board != null && board == before || unreadable >= MAX_UNREADABLE) Look.STILL else Look.MOVING
    }

    override fun onTurnOver() {
        unreadable = 0
    }

    override fun study(frame: Frame, turn: Turn?, askUser: Boolean): Boolean {
        val grid = FourDetector.findGrid(frame) ?: return false
        val textY = grid.bottom + TEXT_GAP
        val pieces = turn?.let { FourDetector.read(frame, grid, it) }
        when {
            pieces != null -> {
                val found = solver.advise(pieces.mine, pieces.theirs, BUDGET_MS)
                if (found == null) host.reset() else host.present(this) { show(grid, pieces, found) }
            }
            turn == null -> if (askUser) host.message("Ce n'est pas ton tour", textY) else host.reset()
            askUser || unreadable >= MAX_UNREADABLE -> host.message("Je n'arrive pas à lire les pions", textY)
            else -> host.reset()
        }
        return true
    }

    private fun show(grid: FourGrid, pieces: FourBoard, found: FourAdvice) {
        // The same board again: what was tried did not work, keep counting.
        if (pieces != board || advice == null) hands.newMove()
        goneStreak = 0
        presence.start()
        board = pieces
        advice = found
        draw(grid, pieces, found)
    }

    private fun draw(grid: FourGrid, pieces: FourBoard, a: FourAdvice) {
        val alone = host.options.playsAlone
        val (title, detail) = describe(a, alone && !hands.gaveUp)
        val content = OverlayContent(
            title = title,
            subtitle = when {
                alone && TouchService.instance == null -> "Autorise-moi à toucher l'écran dans Plato Helper"
                alone && hands.gaveUp -> "Je n'arrive pas à toucher : joue colonne ${a.column + 1}"
                else -> detail
            },
            textY = (grid.bottom + TEXT_GAP) * host.scale, good = a.outlook == Outlook.WIN,
            four = FourDrawing(
                landing = screen(grid.center(a.column, a.row)),
                cellRadius = grid.cellRadius * host.scale,
                gridTop = grid.top * host.scale,
                // When there is a line to block every other column loses: no need for crosses.
                avoid = if (a.blocks) emptyList() else a.avoid.map { grid.center(it, 0).x * host.scale },
                mine = if (host.debug) cells(grid, pieces.mine) else emptyList(),
                theirs = if (host.debug) cells(grid, pieces.theirs) else emptyList()
            )
        )
        host.ui { show(content) }
    }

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

    override fun follow() {
        val a = advice ?: return host.reset()
        val frame = host.grab() ?: return
        val turn = SceneDetector.detectTurn(frame)
        val grid = if (turn != null) FourDetector.findGrid(frame) else null
        val now = if (turn != null && grid != null) FourDetector.read(frame, grid, turn) else null
        goneStreak = if (turn == null) goneStreak + 1 else 0
        if (now != null && now != board || goneStreak >= 2) {
            hands.onPlayed()
            advice = null
            host.progress()
            return host.reset()
        }
        if (turn != null && presence.isGone(grid != null)) return host.reset()
        if (now == null || grid == null || !hands.ready) return
        // The ring around the opponent's piece says that it has landed; do not wait for it forever.
        val landed = now.theirs == 0L || FourDetector.lastPiece(frame, grid) != null
        val top = FourSolver.ROWS - 1
        fun touch(vararg rows: Int) = Gesture.Touch(rows.map { screen(grid.center(a.column, it)) })
        // Where the piece will land, or else at the top of the column.
        val ways = listOf(touch(a.row, top, 0), touch(top, a.row, 0))
        if (hands.play(if (landed) READ_MS else LANDING_MS, ways)) draw(grid, now, a)
    }

    private companion object {
        /** Rarely needed: only to be sure of the result, whatever the phone. */
        const val BUDGET_MS = 8000L
        const val MAX_UNREADABLE = 8
        const val TEXT_GAP = 48f
        /** Playing alone: time left to read the advice, and to let a piece land. */
        const val READ_MS = 700L
        const val LANDING_MS = 3000L
    }
}
