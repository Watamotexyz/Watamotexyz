package com.watamote.plato

import android.graphics.PointF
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
import com.watamote.plato.core.Frame

/** Dots and boxes, "petits carrés": whoever closes a box gets it and plays again. */
class BoxGame(host: Host) : Game(host) {
    private val hands = Hands(host)
    private val presence = Presence()
    /** For the size of the board that is played the most often, until another one comes. */
    private var brain = BoxBrain(BoxLayout(5, 5), host::later)
    private var grid: BoxGrid? = null
    /** The lines as they are now, and since when. */
    private var reading: BoxReading? = null
    private var readingSince = 0L

    /** The one that [advice] is about. */
    private var shown: BoxBoard? = null
    private var advice: BoxAdvice? = null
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
        val found = BoxDetector.findGrid(frame, grid) ?: return Look.ABSENT
        grid = found
        val now = BoxDetector.read(frame, found, turn)
        if (now.board != reading?.board) readingSince = sight.time
        reading = now
        // A line that is hard to tell from the background stays so: this is the best guess.
        return if (sight.time - readingSince >= if (now.isSure) SURE_MS else UNSURE_MS) Look.READY else Look.MOVING
    }

    override fun think(asked: Boolean) {
        val layout = grid?.layout ?: return host.rest()
        val now = reading?.board ?: return host.rest()
        if (brain.layout.columns != layout.columns || brain.layout.rows != layout.rows) brain = BoxBrain(layout, host::later)
        val best = brain.advise(now, BUDGET_MS) ?: return host.rest()
        host.present(this) { show(now, best) }
    }

    private fun show(now: BoxBoard, best: BoxAdvice) {
        // The same board again: what was tried did not work, keep counting.
        if (now != shown || advice == null) hands.newMove()
        mirage = other.takeIf { now == shown }
        other = null
        overSince = 0
        presence.start()
        shown = now
        advice = best
        draw(now, best)
        brain.expect(now, best)
    }

    private fun draw(now: BoxBoard, a: BoxAdvice) {
        val g = grid ?: return
        val trouble = hands.trouble
        val (title, detail) = describe(a, hands.ready && !hands.gaveUp)
        val (from, to) = g.ends(a.line)
        val content = OverlayContent(
            title = title,
            subtitle = when {
                trouble != null -> trouble
                hands.ready && hands.gaveUp -> "${hands.report} : trace-le toi-même"
                else -> detail
            },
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
        val isThere = BoxDetector.findGrid(frame, g) != null
        if (presence.isGone(isThere, sight.time)) return host.reset()
        if (!isThere && !hands.canPlayBlind) return
        val now = if (isThere) BoxDetector.read(frame, g, turn).board else before
        if (now != before && now != mirage) {
            // Our own drawing is over the board: a line that is hard to see can come and go.
            if (now != other) otherSince = sight.time
            other = now
            if (a.line in now.drawn || sight.time - otherSince >= OTHER_MS) return played()
        } else other = null
        if (!hands.ready) return
        val (from, to) = g.ends(a.line).let { screen(it.first) to screen(it.second) }
        fun along(t: Float) = PointF(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
        val ways = listOf(Gesture.Touch(listOf(along(0.5f), along(0.38f), along(0.62f))), Gesture.Slide(from, to), Gesture.Touch(listOf(along(0.5f)), 300))
        if (hands.play(if (a.move == BoxMove.TAKE) TAKE_MS else READ_MS, ways)) draw(before, a)
    }

    /** Closing a box gives another turn: then the next look finds what to do next. */
    private fun played() {
        hands.onPlayed()
        advice = null
        host.reset()
    }

    private companion object {
        const val BUDGET_MS = 700L
        const val SURE_MS = 60L
        const val UNSURE_MS = 700L
        const val OTHER_MS = 250L
        const val OVER_MS = 100L
        /** Playing alone: time left to see the advice. */
        const val READ_MS = 350L
        const val TAKE_MS = 150L
    }
}
