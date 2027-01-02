package com.watamote.plato

import android.graphics.RectF
import com.watamote.plato.core.Area
import com.watamote.plato.core.Budget
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo
import com.watamote.plato.core.Ocho
import com.watamote.plato.core.OchoAction
import com.watamote.plato.core.OchoChoice
import com.watamote.plato.core.OchoDetector
import com.watamote.plato.core.OchoHidden
import com.watamote.plato.core.OchoSeen
import com.watamote.plato.core.OchoSight
import com.watamote.plato.core.OchoSolver
import com.watamote.plato.core.OchoState
import com.watamote.plato.core.OchoTable
import com.watamote.plato.core.OchoTracker
import kotlin.math.abs
import kotlin.math.roundToInt

/** Ocho, a game like Uno: which card to play, and which color to ask for. */
class OchoGame(host: Host) : Game(host) {
    override val kind = GameKind.OCHO

    private val tracker = OchoTracker(host.options.ochoRules)

    private val places = Memo<OchoTable?>()
    private val sights = Memo<OchoSight?>()

    /** Where the pile is in the frame. */
    private var table: OchoTable? = null
    private var searchedAt = 0L
    private var watchedAt = 0L
    /** What was read at the last look, in pixels of the screen, and since when it is like that. */
    private var seen: OchoSight? = null
    private var seenSince = 0L
    private var troubleSince = 0L

    private var state: OchoState? = null
    private var choices: List<OchoChoice> = emptyList()
    /** My cards, as they are read under our drawing. */
    private var handBelow: List<Int>? = null
    private var checkedAt = 0L
    private var misses = 0

    override val area get() = table?.let {
        val unit = Frame.WORK_WIDTH / 720f
        Area(0, it.top.toInt(), Frame.WORK_WIDTH, (it.top + 980 * unit).toInt())
    }

    override fun warmUp() {
        val hand = listOf(0, 5, 14, 20, 30, 33, 45, Ocho.EIGHT)
        val start = OchoState(hand, listOf(OchoHidden(Ocho.DEALT)), 3, 1)
        val solver = OchoSolver()
        solver.compare(start, solver.actions(start, hand.take(2) + Ocho.EIGHT), Budget.ofMillis(800), threads = THREADS)
    }

    override fun placeForText(frame: Frame) = OchoDetector.find(frame)?.let(::textY)

    /** Between the pile and my cards. */
    private fun textY(table: OchoTable) = table.top + 420 * Frame.WORK_WIDTH / 720f

    override fun look(sight: Sight, asked: Boolean): Look {
        // The other games say in the header whose turn it is.
        if (sight.turn != null) return leave()
        if (table == null && !asked && sight.time - searchedAt < SEARCH_MS) return Look.ABSENT
        searchedAt = sight.time
        val frame = sight.frame ?: return leave()
        val found = find(frame) ?: return leave()
        table = found
        if (!found.isMyTurn) {
            seen = null
            // What they do tells what they have.
            if (sight.time - watchedAt > WATCH_MS) {
                watchedAt = sight.time
                read(sight, frame, found)?.let(tracker::watch)
            }
            if (asked) host.message("Ce n'est pas ton tour", textY(found))
            return Look.ABSENT
        }
        val now = read(sight, frame, found)
        if (now == null) {
            seen = null
            if (troubleSince == 0L) troubleSince = sight.time
            else if (sight.time - troubleSince > TROUBLE_MS) {
                troubleSince = Long.MAX_VALUE
                host.message("Je n'arrive pas à lire les cartes", textY(found))
            }
            return Look.MOVING
        }
        troubleSince = 0
        if (seen?.isLike(now) != true) seenSince = sight.time
        seen = now
        val wait = when {
            // I just played or drew: this may still be the turn of the other one.
            tracker.isLate(now) -> LATE_MS
            // The cards light up a bit after the rest.
            now.playable.isEmpty() -> DARK_MS
            else -> STILL_MS
        }
        return if (sight.time - seenSince >= wait) Look.READY else Look.MOVING
    }

    private fun find(frame: Frame) = places.of(frame) { OchoDetector.find(frame) }

    private fun read(sight: Sight, frame: Frame, found: OchoTable) =
        sight.sharp(Area(0, 0, frame.width, frame.height))?.let { sharp -> sights.of(sharp, found) { OchoDetector.read(sharp, found.scaled(host.scale)) } }

    private fun leave(): Look {
        table = null
        seen = null
        troubleSince = 0
        return Look.ABSENT
    }

    override fun think(asked: Boolean) {
        val all = seen ?: return host.rest()
        val now = tracker.update(all)
        if (host.options.ochoRules != tracker.rules) host.options.ochoRules = tracker.rules
        val playable = all.playable.map { it.card }
        val solver = OchoSolver(tracker.rules)
        val best = if (playable.isEmpty()) emptyList()
        else solver.best(now, solver.actions(now, playable), Budget.ofMillis(BUDGET_MS), THREADS)
        tracker.advise(best.firstOrNull()?.action ?: OchoAction(OchoAction.DRAW))
        host.present(this, needsTurn = false) {
            state = now
            choices = best
            handBelow = null
            checkedAt = 0
            misses = 0
            draw()
        }
    }

    private fun draw() {
        val all = seen ?: return
        val place = table ?: return
        val now = state ?: return
        val best = choices.firstOrNull()
        val action = best?.action ?: OchoAction(OchoAction.DRAW)
        val card = all.hand.firstOrNull { it.card == action.card && it.isLit }
        val (title, why) = describe(now, action, best)
        val content = OverlayContent(
            title = title, subtitle = why, textY = textY(place) * host.scale, good = all.hand.size == 1 && card != null,
            pick = PickDrawing(
                from = if (card != null) visible(card, all) else OchoDetector.deck(all.top, all.unit).let {
                    RectF(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat())
                },
                corner = OchoDetector.CORNER * all.unit,
                known = if (host.debug) (all.hand + all.top).map { PickDrawing.Known(visible(it, all), Ocho.name(it.card)) } else emptyList()
            ),
            notes = if (host.debug) notes(all, now) else emptyList()
        )
        host.ui { show(content) }
    }

    /** What can be seen of a card: the next one of the same row is over its right side. */
    private fun visible(card: OchoSeen, all: OchoSight): RectF {
        val next = all.hand.filter { it !== card && it.left > card.left + 1 && abs(it.top - card.top) < 20 * all.unit }.minOfOrNull { it.left }
        val right = minOf(card.left + OchoDetector.WIDTH * all.unit, next ?: Float.MAX_VALUE)
        return RectF(card.left, card.top, right, card.top + OchoDetector.HEIGHT * all.unit)
    }

    private fun describe(now: OchoState, action: OchoAction, best: OchoChoice?): Pair<String, String> {
        if (action.card == OchoAction.DRAW) return when {
            best != null -> "Pioche, garde tes cartes" to odds(best)
            now.owed > 1 -> "Pioche ${now.owed} cartes" to "Rien pour répondre"
            else -> "Pioche une carte" to "Aucune de tes cartes ne va"
        }
        val isLast = now.hand.size == 1
        val title = "Joue ${name(action.card)}" + if (action.color >= 0 && !isLast) ", puis choisis ${COLORS[action.color].uppercase()}" else ""
        return title to if (isLast) "C'est gagné !" else odds(best!!)
    }

    private fun name(card: Int): String {
        val color = Ocho.colorOf(card).let { if (it >= 0) " ${COLORS[it]}" else "" }
        return when (Ocho.kindOf(card)) {
            in 0..7 -> "le ${card % Ocho.KINDS}$color"
            Ocho.NINE -> "le 9$color"
            Ocho.SKIP -> "le passe-tour$color"
            Ocho.REVERSE -> "l'inversion$color"
            Ocho.PLUS_2 -> "le +2$color"
            Ocho.EIGHT -> "le joker 8"
            Ocho.PLUS_4 -> "le +4"
            Ocho.SHIELD -> "le bouclier"
            Ocho.XRAY -> "le rayon X"
            Ocho.SKULL -> "le rouge mort"
            else -> "le bleu bouh"
        }
    }

    private fun odds(best: OchoChoice): String {
        fun percent(chance: Float) = "${(chance * 100).roundToInt()} %"
        val second = choices.firstOrNull { it.action.card != best.action.card && it.action.card != OchoAction.DRAW }
        return "≈ ${percent(best.chance)} de chances de gagner" +
            if (second == null || second.chance >= best.chance) "" else " (${percent(second.chance)} avec ${name(second.action.card)})"
    }

    /** What was read, to check it. */
    private fun notes(all: OchoSight, now: OchoState) = listOf(
        "Dessus : ${Ocho.name(all.top.card)} · couleurs ${(0 until 4).filter { now.color shr it and 1 == 1 }.joinToString("/") { COLORS[it] }} · dû ${now.owed}" +
            " · sens ${if (now.isClockwise) "horaire" else "inverse"} · autres ${all.others.joinToString { "${it.cards}" }}",
        "Inversion rejoue : ${tracker.rules.reverseSkips ?: "?"} · joue la carte piochée : ${tracker.rules.playsDrawn ?: "?"} · ${host.timing}"
    )

    override fun follow(sight: Sight) {
        val frame = sight.frame ?: return
        val shown = seen ?: return done()
        val found = if (sight.turn == null) find(frame) else null
        if (found == null || !found.isMyTurn) {
            if (++misses >= 2) done()
            return
        }
        // It can be my turn again at once. Our drawing has to be there before the first look at my cards.
        if (checkedAt == 0L) checkedAt = sight.time + CHECK_MS
        if (sight.time - checkedAt < CHECK_MS) return
        checkedAt = sight.time
        val now = read(sight, frame, found) ?: return
        val hand = now.hand.map { it.card }
        if (handBelow == null) handBelow = hand
        if (hand == handBelow && now.top.card == shown.top.card) misses = 0 else if (++misses >= 2) done()
    }

    private fun done() {
        seen = null
        host.reset()
    }

    private companion object {
        val COLORS = listOf("rouge", "jaune", "vert", "bleu")
        const val SEARCH_MS = 150L
        const val WATCH_MS = 150L
        const val STILL_MS = 70L
        const val DARK_MS = 400L
        const val LATE_MS = 2000L
        const val TROUBLE_MS = 4000L
        const val CHECK_MS = 200L
        const val BUDGET_MS = 300L
    }
}
