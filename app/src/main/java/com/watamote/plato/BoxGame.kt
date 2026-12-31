package com.watamote.plato

import android.graphics.PointF
import com.watamote.plato.core.BoxAdvice
import com.watamote.plato.core.BoxBoard
import com.watamote.plato.core.BoxDetector
import com.watamote.plato.core.BoxGrid
import com.watamote.plato.core.BoxMove
import com.watamote.plato.core.BoxOutlook
import com.watamote.plato.core.BoxSolver
import com.watamote.plato.core.Frame
import com.watamote.plato.core.SceneDetector
import com.watamote.plato.core.Turn

/** Dots and boxes, "petits carrés": whoever closes a box gets it and plays again. */
class BoxGame(host: Host) : Game(host) {
    private val hands = Hands(host)
    private val presence = Presence()
    private var solver: BoxSolver? = null
    private var grid: BoxGrid? = null
    private var board: BoxBoard? = null
    private var advice: BoxAdvice? = null
    private var unreadable = 0
    private var goneStreak = 0

    override fun look(frame: Frame, turn: Turn): Look {
        val found = BoxDetector.findGrid(frame) ?: return Look.ABSENT
        val before = board
        board = BoxDetector.read(frame, found, turn)
        // Our own button may be over a line: a clean image will tell.
        unreadable = if (board == null) unreadable + 1 else 0
        return if (board != null && board == before || unreadable >= MAX_UNREADABLE) Look.STILL else Look.MOVING
    }

    override fun onTurnOver() {
        unreadable = 0
    }

    override fun study(frame: Frame, turn: Turn?, askUser: Boolean): Boolean {
        val found = BoxDetector.findGrid(frame) ?: return false
        val textY = textY(found)
        val now = turn?.let { BoxDetector.read(frame, found, it) }
        when {
            now != null -> {
                val layout = found.layout
                val brain = solver?.takeIf { it.layout.columns == layout.columns && it.layout.rows == layout.rows }
                    ?: BoxSolver(layout).also { solver = it }
                val best = brain.advise(BooleanArray(layout.lines) { it in now.drawn }, now.lead, BUDGET_MS)
                if (best == null) host.reset() else host.present(this) { show(found, now, best) }
            }
            turn == null -> if (askUser) host.message("Ce n'est pas ton tour", textY) else host.reset()
            askUser || unreadable >= MAX_UNREADABLE -> host.message("Je n'arrive pas à lire les traits", textY)
            else -> host.reset()
        }
        return true
    }

    private fun show(found: BoxGrid, now: BoxBoard, best: BoxAdvice) {
        // The same board again: what was tried did not work, keep counting.
        if (now != board || advice == null) hands.newMove()
        goneStreak = 0
        presence.start()
        unreadable = 0
        grid = found
        board = now
        advice = best
        draw(found, now, best)
    }

    private fun draw(g: BoxGrid, now: BoxBoard, a: BoxAdvice) {
        val alone = host.options.playsAlone
        val (title, detail) = describe(a, alone && !hands.gaveUp)
        val (from, to) = g.ends(a.line)
        val content = OverlayContent(
            title = title,
            subtitle = when {
                alone && TouchService.instance == null -> "Autorise-moi à toucher l'écran dans Plato Helper"
                alone && hands.gaveUp -> "Je n'arrive pas à toucher : trace-le toi-même"
                else -> detail
            },
            textY = textY(g) * host.scale, good = a.outlook == BoxOutlook.WIN || a.move == BoxMove.TAKE,
            box = BoxDrawing(
                from = screen(from), to = screen(to), pitch = g.pitch * host.scale,
                known = if (host.debug) now.drawn.map { line -> g.ends(line).let { screen(it.first) to screen(it.second) } }
                else emptyList()
            )
        )
        host.ui { show(content) }
    }

    private fun describe(a: BoxAdvice, alone: Boolean): Pair<String, String> {
        val boxes = if (a.boxes > 1) "${a.boxes} carrés" else "1 carré"
        val sure = a.outlook == BoxOutlook.WIN
        return when (a.move) {
            BoxMove.TAKE -> (if (alone) "Je ferme $boxes" else "Ferme $boxes !") to "Et on rejoue"
            BoxMove.LEAVE -> (if (alone) "Je trace ici" else "Trace ici, ne les ferme pas") to
                "Je lui laisse $boxes : il devra ouvrir les suivants"
            BoxMove.SAFE -> (if (alone) "Je trace ici" else "Trace ici") to
                if (!sure) "Ça ne lui donne aucun carré"
                else if (alone) "Victoire assurée" else "Victoire assurée si tu suis tous mes traits"
            BoxMove.GIVE -> (if (alone) "Je trace ici" else "Trace ici") to
                if (sure || !a.forced) "Je lui laisse $boxes exprès, pour en reprendre plus"
                else "Obligé d'en donner : $boxes, le moins cher"
        }
    }

    private fun textY(g: BoxGrid) = g.bottom + g.pitch / 2 + 40f

    override fun follow() {
        val g = grid ?: return host.reset()
        val a = advice ?: return host.reset()
        val before = board ?: return host.reset()
        val frame = host.grab() ?: return
        val turn = SceneDetector.detectTurn(frame)
        val now = turn?.let { BoxDetector.read(frame, g, it) }
        goneStreak = if (turn == null) goneStreak + 1 else 0
        if (now != null && now != before || goneStreak >= 2) {
            advice = null
            if (now != null && now.drawn == before.drawn) return host.again() // a box got its color late
            hands.onPlayed()
            host.progress()
            // Closing a box gives another turn.
            val closed = now != null && g.layout.around.any { box -> box.all { it in now.drawn } && box.any { it !in before.drawn } }
            return if (closed) host.again() else host.reset()
        }
        if (turn == null) return
        if (presence.isGone(now != null || BoxDetector.findGrid(frame) != null)) return host.reset()
        if (!hands.ready) return
        val (from, to) = g.ends(a.line).let { screen(it.first) to screen(it.second) }
        fun along(t: Float) = PointF(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
        val ways = listOf(Gesture.Touch(listOf(along(0.5f), along(0.38f), along(0.62f))), Gesture.Slide(from, to))
        if (hands.play(if (a.move == BoxMove.TAKE) 200L else READ_MS, ways)) draw(g, before, a)
    }

    private companion object {
        const val BUDGET_MS = 2500L
        const val MAX_UNREADABLE = 4
        const val READ_MS = 700L
    }
}
