package com.watamote.plato

import android.graphics.RectF
import com.watamote.plato.core.Area
import com.watamote.plato.core.Budget
import com.watamote.plato.core.Domino
import com.watamote.plato.core.DominoAdvice
import com.watamote.plato.core.DominoBoard
import com.watamote.plato.core.DominoChain
import com.watamote.plato.core.DominoChoice
import com.watamote.plato.core.DominoDetector
import com.watamote.plato.core.DominoLine.Side
import com.watamote.plato.core.DominoMode
import com.watamote.plato.core.DominoSight
import com.watamote.plato.core.DominoSolver
import com.watamote.plato.core.DominoState
import com.watamote.plato.core.DominoTracker
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo
import kotlin.math.roundToInt

/** Dominoes: which tile to play, and at which end of the line. */
class DominoGame(host: Host) : Game(host) {
    override val kind = GameKind.DOMINO

    private val tracker = DominoTracker(host.options.dominoFives)
    private val solver = DominoSolver()

    private val places = Memo<DominoBoard?>()
    private val sights = Memo<DominoSight?>()

    /** Where the board is in the frame. */
    private var board: DominoBoard? = null
    private var boardAt = 0L
    private var searchedAt = 0L
    /** All that was read at the last look, in pixels of the screen, and since when it is like that. */
    private var seen: DominoSight? = null
    private var seenSince = 0L
    private var troubleSince = 0L
    /** Our button may have been in the way: it was taken away once this turn. */
    private var hasPeeked = false

    /** What the advice is about; null as long as the picture is not clear. */
    private var state: DominoState? = null
    private var advice: DominoAdvice? = null
    /** My tiles, as they are read under our drawing. */
    private var handBelow = 0
    private var checkedAt = 0L
    /** Looks that did not find the same things as before. */
    private var misses = 0

    override val area get() = board?.let {
        // What is unclear can be anywhere.
        val top = if (state == null) 0f else it.top
        Area(0, top.toInt(), (720 * it.unit).toInt(), (it.bottom + 400 * it.unit).toInt())
    }

    override fun warmUp() {
        solver.advise(DominoState((1 shl Domino.HAND) - 1, 0, DominoChain.EMPTY, Domino.HAND, 14), Budget.ofMillis(1000))
    }

    override fun placeForText(frame: Frame) = DominoDetector.findBoard(frame)?.let(::textY)

    /** Between the other player and the board. */
    private fun textY(board: DominoBoard) = board.top - 50 * board.unit

    override fun look(sight: Sight, asked: Boolean): Look {
        // The whole screen has to be read: not that often when something else is there.
        if (board == null && !asked && sight.time - searchedAt < SEARCH_MS) return Look.ABSENT
        searchedAt = sight.time
        val found = sight.frame?.let { frame -> places.of(frame) { DominoDetector.findBoard(frame) } }
        if (found == null) {
            // A tile may have been in the way.
            if (sight.time - boardAt > GONE_MS) board = null
            forget()
            return Look.ABSENT
        }
        board = found
        boardAt = sight.time
        if (!found.isMyTurn) {
            forget()
            hasPeeked = false
            if (asked) host.message("Ce n'est pas ton tour", textY(found))
            return Look.ABSENT
        }
        val now = sight.sharp(Area(0, 0, sight.frame!!.width, sight.frame!!.height))?.let { sharp -> sights.of(sharp, found) { DominoDetector.read(sharp, found.scaled(host.scale)) } }
        val whole = now?.let { if (it.isWhole) it else it.withAllTiles() } ?: return trouble(sight.time, found)
        if (seen?.isLike(whole) != true) {
            seen = whole
            seenSince = sight.time
            state = null
            return Look.MOVING
        }
        // Those that do not show may also be on their way, and the game may draw for me.
        if (sight.time - seenSince < if (!now.isWhole || whole.bright == 0) DOUBT_MS else STILL_MS) return Look.MOVING
        if (state == null) state = tracker.update(whole) ?: return trouble(sight.time, found)
        troubleSince = 0
        return Look.READY
    }

    private fun forget() {
        seen = null
        state = null
        advice = null
        troubleSince = 0
    }

    private fun trouble(time: Long, board: DominoBoard): Look {
        seen = null
        state = null
        if (troubleSince == 0L) troubleSince = time
        val lasts = time - troubleSince
        if (lasts > PEEK_MS && !hasPeeked) {
            hasPeeked = true
            return Look.READY
        }
        if (lasts > TROUBLE_MS) {
            troubleSince = Long.MAX_VALUE
            host.message("Je n'arrive pas à lire la partie", textY(board))
        }
        return Look.MOVING
    }

    override fun think(asked: Boolean) {
        val s = state ?: return host.reset()
        if (host.options.dominoFives != tracker.isFives) host.options.dominoFives = tracker.isFives
        val best = solver.advise(s, Budget.ofMillis(BUDGET_MS))
        host.present(this, needsTurn = false) {
            advice = best
            misses = 0
            handBelow = 0
            checkedAt = 0
            draw()
        }
    }

    private fun draw() {
        val all = seen ?: return
        val s = state ?: return
        val best = advice?.best
        val spinner = tracker.spinner.takeIf { s.isFives }
        val (title, why) = if (best == null) nothing(s) else describe(s, best, all, spinner)
        val content = OverlayContent(
            title = title, subtitle = why, textY = textY(all.board), good = best != null && (points(s, best) > 0 || all.hand.size == 1),
            pick = best?.let { choice ->
                PickDrawing(
                    from = rect(all.hand.first { it.number == choice.tile }.area), to = rect(all.line.place(choice.tile, choice.end, spinner, all.board)),
                    corner = 20 * all.board.unit,
                    known = if (host.debug) (all.hand + all.line.tiles).map { PickDrawing.Known(rect(it.area), "$it") } else emptyList()
                )
            },
            notes = if (host.debug) notes(all, s) else emptyList()
        )
        host.ui { show(content) }
    }

    private fun rect(a: Area) = RectF(a.left.toFloat(), a.top.toFloat(), a.right.toFloat(), a.bottom.toFloat())

    /** What to do when none of my tiles goes anywhere: the game may do it alone. */
    private fun nothing(s: DominoState) =
        if (s.boneyard > 0) "Pioche" to "Aucune de tes pièces ne va" else "Passe ton tour" to "Aucune de tes pièces ne va"

    private fun describe(s: DominoState, best: DominoChoice, all: DominoSight, spinner: Int?): Pair<String, String> {
        val where = when (all.line.side(best.end, spinner)) {
            Side.LEFT -> " à gauche"
            Side.RIGHT -> " à droite"
            Side.TOP -> " en haut"
            Side.BOTTOM -> " en bas"
            null -> if (s.chain.isEmpty) "" else " contre le ${s.chain.at(best.end, s.isFives)}"
        }
        val points = points(s, best)
        return "Pose le ${Domino.name(best.tile)}$where" + (if (points > 0) " : +$points" else "") to odds(best)
    }

    /** What "all fives" gives at once. */
    private fun points(s: DominoState, c: DominoChoice) = if (!s.isFives) 0 else s.chain.play(c.tile, c.end).sum.takeIf { it % 5 == 0 } ?: 0

    private fun odds(best: DominoChoice): String {
        val a = advice!!
        val second = a.choices.getOrNull(1) ?: return "C'est la seule qui va"
        fun percent(chance: Float) = "${(chance * 100).roundToInt()} %"
        val other = if (second.tile == best.tile) "de l'autre côté" else "avec le ${Domino.name(second.tile)}"
        return (if (a.isSure) "" else "≈ ") + percent(best.chance) + " de chances de gagner" +
            if (second.chance >= best.chance) " (pareil $other)" else " (${percent(second.chance)} $other)"
    }

    /** What was read, to check it. */
    private fun notes(all: DominoSight, s: DominoState) = listOf(
        "Ligne ${all.line.ends.take(2).joinToString(" et ") { "${it?.value ?: "vide"}" }}, ${all.line.tiles.size} pièces · jouables : " +
            Domino.tiles(all.bright).joinToString(" ", transform = Domino::name),
        "L'autre : ${s.theirs} pièces" + s.lacks.joinToString("") { ", ${it.count} sans ${it.values.sorted().joinToString("/")}" } + " · pioche ${s.boneyard}",
        "Points ${s.score} à ${s.theirScore}, but ${s.goal} · " + when (s.mode) {
            DominoMode.DRAW -> "pioche"
            DominoMode.BLOCK -> "bloqué"
            DominoMode.FIVES -> "tous les cinq"
        } + " · ${host.timing}"
    )

    override fun follow(sight: Sight) {
        val frame = sight.frame ?: return
        val found = board ?: return done()
        if (!DominoDetector.isStillMyTurn(frame, found)) {
            if (++misses >= 2) done()
            return
        }
        // It can be my turn again at once. Our drawing has to be there before the first look at my tiles.
        if (checkedAt == 0L) checkedAt = sight.time + CHECK_MS
        if (sight.time - checkedAt < CHECK_MS) return
        checkedAt = sight.time
        val top = (found.bottom + 140 * found.unit).toInt()
        val part = Area(0, top, frame.width, minOf(frame.height, (found.bottom + 410 * found.unit).toInt()))
        val sharp = sight.sharp(part) ?: return
        val hand = DominoDetector.readHand(sharp, found.scaled(host.scale, top * host.scale)).fold(0) { m, t -> m or (1 shl t.number) }
        if (handBelow == 0) handBelow = hand
        if (hand == handBelow) misses = 0 else if (++misses >= 2) done()
    }

    private fun done() {
        forget()
        host.reset()
    }

    private companion object {
        const val SEARCH_MS = 150L
        const val GONE_MS = 3000L
        /** The points may come a bit after the tile. */
        const val STILL_MS = 100L
        const val DOUBT_MS = 1500L
        const val PEEK_MS = 800L
        const val TROUBLE_MS = 4000L
        const val CHECK_MS = 200L
        const val BUDGET_MS = 200L
    }
}
