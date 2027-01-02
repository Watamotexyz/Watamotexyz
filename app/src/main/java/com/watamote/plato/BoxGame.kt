package com.watamote.plato

import com.watamote.plato.core.Area
import com.watamote.plato.core.BoxAdvice
import com.watamote.plato.core.BoxBoard
import com.watamote.plato.core.BoxBrain
import com.watamote.plato.core.BoxDetector
import com.watamote.plato.core.BoxGrid
import com.watamote.plato.core.BoxLayout
import com.watamote.plato.core.BoxMove
import com.watamote.plato.core.BoxOutlook
import com.watamote.plato.core.BoxReading
import com.watamote.plato.core.BoxScores
import com.watamote.plato.core.BoxTurns
import com.watamote.plato.core.ChessDetector
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo
import com.watamote.plato.core.Turn

/** Dots and boxes, "petits carrés": whoever closes a box gets it and plays again. */
class BoxGame(host: Host) : Game(host) {
    override val kind = GameKind.BOXES

    private val presence = Presence()
    private val places = Memo<BoxGrid?>()
    private val readings = Memo<BoxReading>()
    private val allScores = Memo<BoxScores?>()
    /** For the size of the board that is played the most often, until another one comes. */
    private var brain = BoxBrain(BoxLayout(5, 5), host::later)
    private var grid: BoxGrid? = null
    /** The lines as they are now, and since when. */
    private var reading: BoxReading? = null
    private var readingSince = 0L

    /** The one that [advice] is about. */
    private var shown: BoxBoard? = null
    private var advice: BoxAdvice? = null
    /** The lines of the last board where it was my turn for sure: see [BoxTurns]. */
    private var mine: Set<Int>? = null
    private var overSince = 0L
    /** Another board than [shown], if that is true. */
    private var other: BoxBoard? = null
    private var otherSince = 0L
    /** What [shown] looks like under our own drawing, when that is not the same. */
    private var mirage: BoxBoard? = null

    override val area get() = grid?.let {
        val edge = it.pitch / 2
        Area((it.left - edge).toInt(), (it.top - edge).toInt(), (it.left + it.columns * it.pitch + edge).toInt(), (it.bottom + edge).toInt())
    }

    override fun warmUp() = brain.warmUp()

    override fun placeForText(frame: Frame) = BoxDetector.findGrid(frame, grid)?.let(::textY)

    override fun look(sight: Sight, asked: Boolean): Look {
        val turn = sight.turn
        if (turn == null) {
            reading = null
            return Look.ABSENT
        }
        val frame = sight.frame ?: return Look.ABSENT
        val found = find(frame) ?: return Look.ABSENT
        // An almost empty chess board looks the same.
        if (found !== grid && (ChessDetector.find(frame) ?: ChessDetector.find(frame, size = 10)) != null) return Look.ABSENT
        grid = found
        val seen = read(frame, found, turn)
        val scores = sight.sharp(Area(0, 0, frame.width, turn.y.toInt()))?.let { top -> allScores.of(top, turn) { BoxDetector.scores(top, turn, host.scale) } }
        val isRight = scores == null || scores.mine + scores.theirs == BoxDetector.closed(found.layout, seen.board.drawn)
        val now = if (scores == null || !isRight) seen else BoxReading(seen.board.copy(lead = scores.mine - scores.theirs), seen.isSure)
        if (now.board != reading?.board) readingSince = sight.time
        reading = now
        val isMine = mine?.let { BoxTurns.isMine(found.layout, it, now.board.drawn) }
        val wait = when {
            // I just played, or their line does not show yet.
            isMine == false -> LATE_MS
            // A line that is hard to tell from the background stays so: this is the best guess.
            !now.isSure || !isRight -> UNSURE_MS
            isMine == null -> FIRST_MS
            else -> SURE_MS
        }
        return if (sight.time - readingSince >= wait) Look.READY else Look.MOVING
    }

    private fun find(frame: Frame) = places.of(frame, grid) { BoxDetector.findGrid(frame, grid) }

    private fun read(frame: Frame, grid: BoxGrid, turn: Turn) = readings.of(frame, grid, turn) { BoxDetector.read(frame, grid, turn) }

    override fun think(asked: Boolean) {
        val layout = grid?.layout ?: return host.rest()
        val now = reading?.board ?: return host.rest()
        if (brain.layout.columns != layout.columns || brain.layout.rows != layout.rows) brain = BoxBrain(layout, host::later)
        val best = brain.advise(now, if (layout.lines - now.drawn.size in DECISIVE) LONG_BUDGET_MS else BUDGET_MS) ?: return host.rest()
        host.present(this) { show(now, best) }
    }

    private fun show(now: BoxBoard, best: BoxAdvice) {
        mirage = other.takeIf { now == shown }
        other = null
        overSince = 0
        presence.start()
        shown = now
        mine = now.drawn
        advice = best
        draw(now, best)
        brain.expect(now, best)
    }

    private fun draw(now: BoxBoard, a: BoxAdvice) {
        val g = grid ?: return
        val (title, detail) = describe(a)
        val (from, to) = g.ends(a.line)
        val content = OverlayContent(
            title = title, subtitle = detail,
            textY = textY(g) * host.scale, good = a.outlook == BoxOutlook.WIN || a.move == BoxMove.TAKE,
            box = BoxDrawing(
                from = screen(from), to = screen(to), pitch = g.pitch * host.scale,
                known = if (host.debug) now.drawn.map { line -> g.ends(line).let { screen(it.first) to screen(it.second) } }
                else emptyList()
            ),
            notes = if (host.debug) listOf(host.timing, "${now.drawn.size} traits lus" + if (reading?.isSure == true) "" else ", pas tous sûrs")
            else emptyList()
        )
        host.ui { show(content) }
    }

    private fun describe(a: BoxAdvice): Pair<String, String> {
        val boxes = if (a.boxes > 1) "${a.boxes} carrés" else "1 carré"
        val sure = a.outlook == BoxOutlook.WIN
        return when (a.move) {
            BoxMove.TAKE -> "Ferme $boxes !" to "Et on rejoue"
            BoxMove.LEAVE -> "Trace ici et laisse-lui $boxes" to
                "Ne les ferme pas : il devra t'ouvrir les suivants"
            BoxMove.SAFE -> "Trace ici" to
                if (sure) "Victoire assurée si tu suis tous mes traits" else "Ça ne lui donne aucun carré"
            BoxMove.GIVE -> "Trace ici" to
                if (sure || !a.forced) "Je lui laisse $boxes exprès, pour en reprendre plus"
                else "Obligé d'en donner : $boxes, le moins cher"
        }
    }

    private fun textY(g: BoxGrid) = g.bottom + g.pitch / 2 + 40f

    override fun follow(sight: Sight) {
        val g = grid ?: return host.reset()
        val a = advice ?: return host.reset()
        val before = shown ?: return host.reset()
        val turn = sight.turn
        if (turn == null) {
            if (overSince == 0L) overSince = sight.time
            if (sight.time - overSince >= OVER_MS) played()
            return
        }
        overSince = 0
        val frame = sight.frame ?: return
        val isThere = find(frame) != null
        if (presence.isGone(isThere, sight.time)) return host.reset()
        if (!isThere) return
        val now = read(frame, g, turn).board
        if (now.drawn != before.drawn && now.drawn != mirage?.drawn) {
            // Our own drawing is over the board: a line that is hard to see can come and go.
            if (now.drawn != other?.drawn) otherSince = sight.time
            other = now
            val isPlayed = a.line in now.drawn
            // Lines are never taken away: this is more likely to be a mistake than another game.
            val wait = if (now.drawn.containsAll(before.drawn)) OTHER_MS else ODD_MS
            if (isPlayed || sight.time - otherSince >= wait) played()
        } else other = null
    }

    /** Closing a box gives another turn: then the next look finds what to do next. */
    private fun played() {
        advice = null
        host.reset()
    }

    private companion object {
        const val BUDGET_MS = 350L
        /** With that many lines left, the winner is about to be known. Less time there loses games against a strong player. */
        val DECISIVE = 34..46
        const val LONG_BUDGET_MS = 1800L
        const val SURE_MS = 50L
        /** Nothing is known yet of this game: a line may still be about to show. */
        const val FIRST_MS = 250L
        const val UNSURE_MS = 900L
        /** When the lines say that it is not my turn, and the header that it is. */
        const val LATE_MS = 4000L
        const val OTHER_MS = 200L
        const val ODD_MS = 1500L
        const val OVER_MS = 60L
    }
}
