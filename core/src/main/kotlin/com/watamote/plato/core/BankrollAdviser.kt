package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Follows a game from picture to picture: pawns hide some squares, and the pictures say more and
 * more about the prices.
 */
class BankrollTracker(private val facts: BankrollFacts) {
    private var last: BankrollState? = null
    /** Whether [facts] changed since the last time this was asked. */
    var hasLearned = false
        get() = field.also { field = false }
        private set

    fun update(s: BankrollSight): BankrollState {
        val before = last?.takeIf { it.players == s.cash.size && (s.turnsLeft == 0 || it.turnsLeft >= s.turnsLeft) }
        val owner = IntArray(Bankroll.count) { if (s.owner[it] == BankrollSight.HIDDEN) before?.owner?.get(it) ?: -1 else s.owner[it] }
        val now = BankrollState(
            s.cash, IntArray(s.at.size) { if (s.at[it] >= 0) s.at[it] else before?.at?.get(it) ?: 0 }, owner,
            turnsLeft = if (s.turnsLeft > 0) s.turnsLeft else before?.turnsLeft ?: 0, goal = if (s.goal > 0) s.goal else before?.goal ?: 0
        )
        learn(now, s)
        for (i in owner.indices) if (owner[i] >= 0) {
            now.shown[i] = if (s.shown[i] > 0) s.shown[i] else before?.shown?.get(i)?.takeIf { sameOwners(before, now, i) } ?: 0
            now.buildings[i] = if (now.hasColor(owner[i], i)) buildings(i, now.shown[i]) ?: before?.buildings?.get(i) ?: 0 else 0
        }
        // Nobody can see how long they still have to stay.
        for (p in 1 until now.players) if (now.at[p] == Bankroll.JAIL) now.jail[p] = 2
        last = now
        return now
    }

    private fun sameOwners(a: BankrollState, b: BankrollState, square: Int): Boolean {
        val group = Bankroll.squares[square].group
        val like = if (group >= 0) Bankroll.groups[group].toList() else Bankroll.squares.indices.filter { Bankroll.squares[it].kind == Bankroll.Kind.PUBLIC }
        return like.all { a.owner[it] == b.owner[it] }
    }

    /** How many of them make this rent, when the whole color has the same owner. */
    private fun buildings(square: Int, rent: Int): Int? {
        if (rent <= 0) return null
        val card = facts[square]
        val alone = (card.rent * facts.fullColor).roundToInt()
        return (0..Bankroll.MAX_BUILDINGS).minByOrNull { abs(alone + (if (it > 0) card.extras[it - 1] else 0) - rent) }
    }

    private fun learn(now: BankrollState, s: BankrollSight) {
        var isNew = false
        s.offer?.let { o -> if (o.card != null) isNew = facts.learn(o.square, o.card) }
        for (i in now.owner.indices) if (now.owner[i] >= 0 && s.shown[i] > 0) {
            val group = Bankroll.squares[i].group
            if (group >= 0 && Bankroll.groups[group].count { now.owner[it] == now.owner[i] } == 1) isNew = facts.learnRent(i, s.shown[i]) || isNew
        }
        for (cities in Bankroll.groups) {
            if (now.owner[cities[0]] < 0 || !now.hasColor(now.owner[cities[0]], cities[0])) continue
            // It was not a moment ago: nobody had the time to build.
            val wasWhole = last?.let { b -> cities.all { b.owner[it] == now.owner[it] } } ?: true
            val rents = cities.filter { s.shown[it] > 0 }.associateWith { s.shown[it] }
            if (!wasWhole && rents.isNotEmpty()) isNew = facts.learnFullColor(rents) || isNew
        }
        for (p in 0 until now.players) isNew = learnPublicPrice(now, p, s.worth[p]) || isNew
        if (isNew) hasLearned = true
    }

    /** It is written nowhere on the board, but it is a part of what the player is worth. */
    private fun learnPublicPrice(now: BankrollState, player: Int, worth: Int): Boolean {
        val mine = now.owner.indices.filter { now.owner[it] == player }
        val publics = mine.filter { Bankroll.squares[it].kind == Bankroll.Kind.PUBLIC }
        if (publics.isEmpty() || mine.any { now.hasColor(player, it) }) return false
        val price = (worth - now.cash[player] - (mine - publics.toSet()).sumOf { facts[it].price }) / publics.size
        if (price !in 50..600 || price % 10 != 0 || publics.all { facts[it].price == price }) return false
        for (i in publics) facts.learn(i, facts[i].copy(price = price))
        return true
    }
}

/** What happens if the die shows [die]. */
class BankrollLanding(val die: Int, val square: Int, val what: What, val rent: Int) {
    enum class What { BUY, SKIP, TOO_EXPENSIVE, RENT, NOTHING }
}

class BankrollAdvice(
    val action: BankrollAction,
    /** To win the game, from 0 to 1. */
    val chance: Float,
    /** The same for the other choice, when there are two. */
    val otherwise: Float?,
    val why: Why?,
    /** For each number of the die, before rolling. */
    val landings: List<BankrollLanding> = emptyList(),
    /** What to accept in exchange, at an auction. */
    val accept: List<Int> = emptyList()
) {
    enum class Why { COMPLETES, STOPS_THEM, SPOILED, SAVES }
}

/** Decides what to do in a game of Bankroll. */
class BankrollAdviser(private val facts: BankrollFacts, private val quickMs: Long = QUICK_MS, threads: Int = 1) {
    private val solver = BankrollSolver(facts, threads)

    /** Buy the city where I am, or not? */
    fun offer(state: BankrollState, budget: Budget): BankrollAdvice {
        val choices = solver.compare(state, BUY_OR_PASS, budget)
        val best = prefer(choices)
        val square = state.at[0]
        val group = Bankroll.squares[square].group
        val others = if (group < 0) emptyList() else Bankroll.groups[group].filter { it != square }.map { state.owner[it] }
        val why = when {
            best.action == BankrollAction.Buy && others.isNotEmpty() && others.all { it == 0 } -> BankrollAdvice.Why.COMPLETES
            best.action == BankrollAction.Buy && others.isNotEmpty() && others[0] > 0 && others.all { it == others[0] } -> BankrollAdvice.Why.STOPS_THEM
            best.action == BankrollAction.Pass -> if (others.any { it > 0 }) BankrollAdvice.Why.SPOILED else BankrollAdvice.Why.SAVES
            else -> null
        }
        return BankrollAdvice(best.action, best.chance, choices.first { it !== best }.chance, why)
    }

    /** Cities are what makes one win: money is only kept for a clear reason. */
    private fun prefer(choices: List<BankrollChoice>) = clearlyBest(choices, BankrollAction.Buy, CLEAR)

    /** The best choice when it is better than the [usual] one by [margin], and not just because of luck. */
    private fun clearlyBest(choices: List<BankrollChoice>, usual: BankrollAction, margin: Float): BankrollChoice {
        val other = choices.first { it.action == usual }
        val best = choices[0]
        // One percent more or less means little in an even game, and a lot when it is nearly over.
        val scale = 4 * best.chance * (1 - best.chance)
        return if (best.chance - other.chance < maxOf(margin * scale, 2.5f * best.doubt)) other else best
    }

    /** Before rolling: build or sell something first? And what can happen then. */
    fun roll(state: BankrollState, budget: Budget): BankrollAdvice {
        val choices = solver.compare(state, solver.beforeRolling(state), budget.part(quickMs))
        val roll = choices.first { it.action == BankrollAction.Roll }
        val best = clearlyBest(choices, BankrollAction.Roll, SMALL)
        val landings = (1..6).map { landing(state, it, budget.part(quickMs / 3)) }
        return BankrollAdvice(best.action, best.chance, roll.chance.takeIf { best !== roll }, null, landings)
    }

    private fun landing(state: BankrollState, die: Int, budget: Budget): BankrollLanding {
        val to = state.at[0] + die
        val square = to % Bankroll.count
        val salary = if (to >= Bankroll.count) Bankroll.SALARY else 0
        val owner = state.owner[square]
        val what = when {
            !Bankroll.squares[square].isForSale || owner == 0 -> BankrollLanding.What.NOTHING
            owner > 0 -> BankrollLanding.What.RENT
            state.cash[0] + salary < facts[square].price -> BankrollLanding.What.TOO_EXPENSIVE
            else -> {
                val there = state.copy(
                    IntArray(state.players) { state.cash[it] + if (it == 0) salary else 0 }, IntArray(state.players) { if (it == 0) square else state.at[it] }
                )
                val buys = prefer(solver.compare(there, BUY_OR_PASS, budget)).action == BankrollAction.Buy
                if (buys) BankrollLanding.What.BUY else BankrollLanding.What.SKIP
            }
        }
        return BankrollLanding(die, square, what, if (owner > 0) state.rent(square, facts) else 0)
    }

    /** In jail: pay or wait? */
    fun jail(state: BankrollState, budget: Budget): BankrollAdvice {
        val choices = solver.compare(state, listOf(BankrollAction.PayBail, BankrollAction.StayInJail), budget)
        return BankrollAdvice(choices[0].action, choices[0].chance, choices[1].chance, null)
    }

    /**
     * At an auction that I started: what to offer. The other players then choose what they give, and
     * I can refuse.
     * @return null when there is nothing to exchange
     */
    fun auction(state: BankrollState, budget: Budget): BankrollAdvice? {
        val swaps = (1 until state.players).flatMap { solver.swaps(state, it) }
        if (swaps.isEmpty()) return null
        val choices = solver.compare(state, listOf(BankrollAction.Pass) + swaps, budget)
        val refuse = choices.first { it.action == BankrollAction.Pass }.chance
        val byOffer = choices.filter { it.action is BankrollAction.Swap }.groupBy { (it.action as BankrollAction.Swap).give }
        val (_, offers) = byOffer.maxByOrNull { (_, c) -> c.map { maxOf(it.chance, refuse) }.average() }!!
        val good = offers.filter { it.chance > refuse + maxOf(SMALL, 2 * it.doubt) }
        return BankrollAdvice(offers[0].action, offers[0].chance, refuse, null, accept = good.map { (it.action as BankrollAction.Swap).take })
    }

    private companion object {
        val BUY_OR_PASS = listOf(BankrollAction.Buy, BankrollAction.Pass)
        /** Differences of chances, in an even game: worth keeping the money, and more than luck. */
        const val CLEAR = 0.02f
        const val SMALL = 0.005f
        const val QUICK_MS = 150L
    }
}
