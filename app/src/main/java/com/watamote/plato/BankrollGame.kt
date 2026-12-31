package com.watamote.plato

import android.graphics.PointF
import android.graphics.RectF
import com.watamote.plato.core.Area
import com.watamote.plato.core.Bankroll
import com.watamote.plato.core.BankrollAction
import com.watamote.plato.core.BankrollAdvice
import com.watamote.plato.core.BankrollAdviser
import com.watamote.plato.core.BankrollButtons
import com.watamote.plato.core.BankrollDetector
import com.watamote.plato.core.BankrollFacts
import com.watamote.plato.core.BankrollGrid
import com.watamote.plato.core.BankrollLanding
import com.watamote.plato.core.BankrollSight
import com.watamote.plato.core.BankrollState
import com.watamote.plato.core.BankrollTracker
import com.watamote.plato.core.Budget
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Pt
import kotlin.math.roundToInt

/** Bankroll: what to buy, to build and to sell, and what the die can bring. */
class BankrollGame(host: Host) : Game(host) {
    private val facts = BankrollFacts.load(host.options.bankrollPrices)
    private val tracker = BankrollTracker(facts)
    private val adviser = BankrollAdviser(facts)
    private val hands = Hands(host)

    /** Where the board is in the frame. */
    private var grid: BankrollGrid? = null
    private var searchedAt = 0L
    /** What could be done at the last look, and since when. */
    private var buttons: BankrollButtons? = null
    private var buttonsSince = 0L
    /** All that was read then, in pixels of the screen, and when. */
    private var seen: BankrollSight? = null
    private var seenAt = 0L
    private var troubleSince = 0L

    /** What is on screen, and about what. */
    private var advice: BankrollAdvice? = null
    private var state: BankrollState? = null
    /** Looks that did not find the same buttons as before. */
    private var misses = 0

    override val pace = 150L

    override val area get() = grid?.let {
        Area(0, (it.top - 100 * it.unit).toInt(), (BankrollGrid.WIDTH * it.unit).toInt(), (it.top + 978 * it.unit).toInt())
    }

    override fun warmUp() {
        val start = BankrollState(intArrayOf(600, 700), intArrayOf(2, 9), turnsLeft = 28)
        BankrollAdviser(BankrollFacts()).roll(start, Budget.ofMillis(1500))
    }

    override fun placeForText(frame: Frame) = BankrollDetector.findGrid(frame, grid)?.let(::textY)

    private fun textY(grid: BankrollGrid) = grid.top - 85 * grid.unit

    override fun look(sight: Sight, asked: Boolean): Look {
        // The other games say in the header whose turn it is.
        if (sight.turn != null) return leave()
        // For this one the whole screen has to be read: not that often when something else is there.
        if (grid == null && !asked && sight.time - searchedAt < SEARCH_MS) return Look.ABSENT
        searchedAt = sight.time
        val frame = sight.frame ?: return leave()
        val before = grid
        val found = BankrollDetector.findGrid(frame, before) ?: return leave()
        grid = found
        val now = BankrollDetector.findButtons(frame, found)
        if (before?.isDark != found.isDark || !now.isLike(buttons)) {
            buttonsSince = sight.time
            seen = null
        }
        buttons = now
        val stillFor = sight.time - buttonsSince
        return when {
            now.roll != null || now.buy != null && now.pass != null -> when {
                stillFor < STILL_MS -> Look.MOVING
                seen != null && !asked -> Look.READY
                else -> {
                    seen = read(sight, frame, found, now)
                    if (seen == null) return trouble(sight.time, found)
                    troubleSince = 0
                    if (seen?.offer != null || now.roll != null) Look.READY else unknown()
                }
            }
            // The jail and the auction: nobody showed us their buttons yet.
            now.isMyTurn || asked -> {
                if (stillFor < UNKNOWN_MS) return Look.MOVING
                if (seen == null || sight.time - seenAt > UNKNOWN_MS) seen = read(sight, frame, found, now)
                unknown()
            }
            else -> Look.ABSENT
        }
    }

    private fun unknown() = if (seen?.at?.get(0).let { it == Bankroll.JAIL || it == Bankroll.AUCTION }) Look.READY else Look.ABSENT

    private fun read(sight: Sight, frame: Frame, found: BankrollGrid, now: BankrollButtons): BankrollSight? {
        seenAt = sight.time
        val sharp = sight.sharp(Area(0, 0, frame.width, frame.height)) ?: return null
        return BankrollDetector.read(sharp, found.scaled(host.scale), now.scaled(host.scale))
    }

    private fun leave(): Look {
        grid = null
        forget()
        return Look.ABSENT
    }

    private fun forget() {
        buttons = null
        seen = null
        troubleSince = 0
        advice = null
    }

    private fun trouble(time: Long, grid: BankrollGrid): Look {
        if (troubleSince == 0L) troubleSince = time
        else if (time - troubleSince > TROUBLE_MS) {
            troubleSince = Long.MAX_VALUE
            host.message("Je n'arrive pas à lire la partie", textY(grid))
        }
        return Look.MOVING
    }

    override fun think(asked: Boolean) {
        val all = seen ?: return host.rest()
        val now = tracker.update(all)
        if (tracker.hasLearned) host.options.bankrollPrices = facts.save()
        val budget = Budget.ofMillis(BUDGET_MS)
        val offer = all.offer?.takeIf { now.owner[it.square] < 0 }
        val best = when {
            offer != null -> {
                now.at[0] = offer.square
                adviser.offer(now, budget)
            }
            all.roll != null -> adviser.roll(now, budget)
            now.at[0] == Bankroll.JAIL -> adviser.jail(now, budget)
            now.at[0] == Bankroll.AUCTION -> adviser.auction(now, budget)
            else -> null
        } ?: return host.rest()
        host.present(this, needsTurn = false) {
            state = now
            advice = best
            misses = 0
            hands.newMove()
            draw()
        }
    }

    /** The button that does what is advised, or else the one that goes on without it. */
    private fun button() = when (advice?.action) {
        BankrollAction.Buy -> seen?.offer?.buy
        BankrollAction.Pass -> seen?.offer?.pass
        else -> seen?.roll
    }

    /** Something to do on the board first, which nobody showed us yet: only the player can do it. */
    private val isManual get() = advice?.action.let { it is BankrollAction.Build || it is BankrollAction.Sell }

    private fun draw() {
        val all = seen ?: return
        val now = state ?: return
        val a = advice ?: return
        val alone = hands.ready && !hands.gaveUp
        val (title, why) = describe(now, a, alone)
        val hint = when {
            host.options.playsAlone && !hands.ready -> "Pour que je joue seul, ouvre Plato Helper"
            hands.ready && hands.gaveUp -> "Je n'arrive pas à toucher : à toi de jouer"
            alone && isManual -> "$why, sinon je lance"
            else -> why
        }
        val content = OverlayContent(
            title = title, subtitle = listOf(hint, odds(a)).filter { it.isNotEmpty() }.joinToString("\n"),
            textY = textY(all.grid), good = a.why == BankrollAdvice.Why.COMPLETES,
            bank = BankDrawing(
                button = if (isManual) null else button()?.let { RectF(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) },
                square = when (val action = a.action) {
                    is BankrollAction.Build -> square(all.grid, action.square)
                    is BankrollAction.Sell -> square(all.grid, action.square)
                    is BankrollAction.Swap -> square(all.grid, action.give)
                    else -> null
                },
                landings = if (all.at[0] >= 0) a.landings.map { landing(all.grid, now, it) } else emptyList(),
                middle = all.grid.run { RectF(107 * unit, top + 108 * unit, 613 * unit, top + 612 * unit) }
            ),
            notes = if (host.debug) notes(all, now) else emptyList()
        )
        host.ui { show(content) }
    }

    private fun square(grid: BankrollGrid, square: Int) = grid.corner(square).let {
        RectF(it.x, it.y, it.x + BankrollGrid.SIZE * grid.unit, it.y + BankrollGrid.SIZE * grid.unit)
    }

    private fun landing(grid: BankrollGrid, state: BankrollState, l: BankrollLanding): BankDrawing.Landing {
        val (text, mood) = when (l.what) {
            BankrollLanding.What.BUY -> "achète, $${facts[l.square].price}" to BankDrawing.Mood.GOOD
            BankrollLanding.What.SKIP -> "passe" to BankDrawing.Mood.CALM
            BankrollLanding.What.TOO_EXPENSIVE -> "trop cher" to BankDrawing.Mood.CALM
            BankrollLanding.What.RENT -> "loyer : −$${l.rent}" to BankDrawing.Mood.BAD
            BankrollLanding.What.NOTHING -> when (Bankroll.squares[l.square].kind) {
                Bankroll.Kind.JAIL -> "3 tours de prison" to BankDrawing.Mood.BAD
                Bankroll.Kind.CHANCE -> "surprise" to BankDrawing.Mood.CALM
                Bankroll.Kind.AUCTION -> "échange" to BankDrawing.Mood.CALM
                Bankroll.Kind.START -> "départ" to BankDrawing.Mood.GOOD
                else -> "à toi" to BankDrawing.Mood.CALM
            }
        }
        // On the inner side of the square, which stays readable.
        val inward = when (l.square) {
            in 1..6 -> Pt(1f, 0f)
            in 8..13 -> Pt(0f, 1f)
            in 15..20 -> Pt(-1f, 0f)
            in 22..27 -> Pt(0f, -1f)
            else -> Pt(if (l.square < 14) 1f else -1f, if (l.square == 0 || l.square == 21) -1f else 1f)
        }
        val half = BankrollGrid.SIZE / 2 * grid.unit
        val center = grid.center(l.square)
        val passes = l.square < state.at[0]
        return BankDrawing.Landing(
            PointF(center.x + inward.x * half, center.y + inward.y * half), l.die, name(l.square), if (passes) "$text (+$${Bankroll.SALARY})" else text, mood
        )
    }

    private fun name(square: Int) = Bankroll.squares[square].name

    /** What to do, and why or how. */
    private fun describe(state: BankrollState, a: BankrollAdvice, alone: Boolean): Pair<String, String> = when (val action = a.action) {
        BankrollAction.Roll -> (if (alone) "Je lance le dé" else "Lance le dé") to ""
        BankrollAction.Buy -> (if (alone) "J'achète ${name(state.at[0])}" else "Achète ${name(state.at[0])}") to when (a.why) {
            BankrollAdvice.Why.COMPLETES -> "Tu auras toute la couleur !"
            BankrollAdvice.Why.STOPS_THEM -> "Sinon l'autre peut avoir toute la couleur"
            else -> ""
        }
        BankrollAction.Pass -> (if (alone) "Je passe ${name(state.at[0])}" else "Passe, garde ton argent") to
            if (a.why == BankrollAdvice.Why.SPOILED) "L'autre a déjà une ville de cette couleur" else ""
        is BankrollAction.Build -> "Construis sur ${name(action.square)}" to "Touche la ville avant de lancer"
        is BankrollAction.Sell -> "Vends ${name(action.square)}" to "Touche la ville avant de lancer"
        BankrollAction.PayBail -> "Paie pour sortir de prison" to ""
        BankrollAction.StayInJail -> "Reste en prison, ne paie pas" to ""
        is BankrollAction.Swap -> "Enchère : propose ${name(action.give)}" to
            if (a.accept.isEmpty()) "Refuse ce qu'on te donne en échange" else "Accepte seulement ${a.accept.take(3).joinToString(", ", transform = ::name)}"
    }

    private fun odds(a: BankrollAdvice): String {
        fun percent(chance: Float) = "${(chance * 100).roundToInt()} %"
        val other = when (a.action) {
            BankrollAction.Buy -> "si tu passes"
            BankrollAction.Pass -> "si tu achètes"
            BankrollAction.PayBail -> "si tu restes"
            BankrollAction.StayInJail -> "si tu paies"
            else -> "sinon"
        }
        return "≈ ${percent(a.chance)} de chances de gagner" + a.otherwise?.let {
            if (it > a.chance) " (à peu près pareil $other)" else " (${percent(it)} $other)"
        }.orEmpty()
    }

    /** What was read, to check it. */
    private fun notes(all: BankrollSight, state: BankrollState) = all.cash.indices.map { p ->
        val mine = state.owner.indices.filter { state.owner[it] == p }
        val gap = all.worth[p] - state.worth(p, facts)
        (if (p == 0) "Moi" else "Autre") + " $${all.cash[p]} (${all.worth[p]}) à ${name(state.at[p])}" + (if (gap != 0) " écart $gap" else "") +
            mine.joinToString("") { " · ${name(it).take(4)} ${state.rent(it, facts)}" }
    } + "Tours ${all.turnsLeft} · but ${all.goal} · ${host.timing}"

    override fun follow(sight: Sight) {
        val frame = sight.frame ?: return
        val shown = seen ?: return done()
        val found = if (sight.turn == null) BankrollDetector.findGrid(frame, grid) else null
        val now = found?.let { BankrollDetector.findButtons(frame, it) }
        if (now == null || found.isDark != shown.grid.isDark || !now.isLike(buttons)) {
            if (++misses >= 2) done()
            return
        }
        misses = 0
        // Something was still moving, or the player built or sold something.
        if (!host.debug && sight.time - seenAt > CHECK_MS) {
            val again = read(sight, frame, found, now)
            if (again != null && !again.isLike(shown)) return done()
        }
        val at = button() ?: return
        val touch = Gesture.Touch(listOf(PointF((at.left + at.right) / 2f, (at.top + at.bottom) / 2f)))
        if (hands.ready && hands.play(if (isManual) MANUAL_MS else READ_MS, listOf(touch))) draw()
    }

    private fun done() {
        hands.onPlayed()
        forget()
        host.reset()
    }

    private companion object {
        const val SEARCH_MS = 400L
        const val STILL_MS = 100L
        const val UNKNOWN_MS = 500L
        const val CHECK_MS = 700L
        const val TROUBLE_MS = 4000L
        const val BUDGET_MS = 700L
        /** Playing alone: time left to see the advice, and to do what only the player can. */
        const val READ_MS = 700L
        const val MANUAL_MS = 9000L
    }
}
