package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Something that I can do in a game of Bankroll. */
sealed interface BankrollAction {
    data object Roll : BankrollAction
    /** The square where I am. */
    data object Buy : BankrollAction
    data object Pass : BankrollAction
    /** One more building there, and what else is good to build, before rolling. */
    data class Build(val square: Int) : BankrollAction
    /** And whatever else has to be sold, then build if that is possible, before rolling. */
    data class Sell(val square: Int) : BankrollAction
    /** To leave the jail at the next turn. */
    data object PayBail : BankrollAction
    data object StayInJail : BankrollAction
    /** One of my squares for one of another player's. */
    data class Swap(val give: Int, val take: Int) : BankrollAction
}

/**
 * @param chance to win the game after that, from 0 to 1
 * @param doubt how much luck there is in its difference with the first action that it was compared to
 */
class BankrollChoice(val action: BankrollAction, val chance: Float, val doubt: Float)

/**
 * Compares what can be done by playing the rest of the game thousands of times, with the same dice
 * for each choice. The other players then buy all that they can, and I do what wins most often
 * against them.
 */
class BankrollSolver(private val facts: BankrollFacts) {
    /**
     * @param games for each choice, when there is enough time
     * @return the best choice first
     */
    fun compare(state: BankrollState, actions: List<BankrollAction>, budget: Budget, games: Int = 10_000): List<BankrollChoice> {
        val table = Table(state, facts)
        val wins = FloatArray(actions.size)
        /** Squares of the differences with the first one. */
        val gaps = FloatArray(actions.size)
        var played = 0
        while (played < games) {
            var first = 0f
            for (i in actions.indices) {
                val won = table.play(actions[i], played.toLong())
                if (i == 0) first = won
                wins[i] += won
                gaps[i] += (won - first) * (won - first)
            }
            played++
            if (played % 50 == 0 && (budget.isOver || played >= 2000 && isClear(wins, gaps))) break
        }
        return actions.indices.map { BankrollChoice(actions[it], wins[it] / played, sqrt(gaps[it]) / played) }.sortedByDescending { it.chance }
    }

    /** Whether more games cannot change which one is the best. */
    private fun isClear(wins: FloatArray, gaps: FloatArray): Boolean {
        val best = wins.indices.maxByOrNull { wins[it] }!!
        return wins.indices.all { it == best || wins[best] - wins[it] > 4 * (sqrt(gaps[it]) + sqrt(gaps[best])) }
    }

    /** What is worth comparing before I roll. */
    fun beforeRolling(state: BankrollState): List<BankrollAction> {
        val mine = state.owner.indices.filter { state.owner[it] == 0 }
        val lots = mine.filter { state.hasColor(0, it) && state.buildings[it] < Bankroll.MAX_BUILDINGS }
        val builds = lots.filter { state.cash[0] >= facts[it].building }
        val risk = (1..6).maxOf { die ->
            val square = (state.at[0] + die) % Bankroll.count
            if (state.owner[square] > 0) state.rent(square, facts) else 0
        }
        val sells = when {
            state.cash[0] < 0 || state.cash[0] - risk < Bankroll.LOWEST_CASH -> mine
            // To build with the money.
            lots.isNotEmpty() && builds.isEmpty() -> mine.filter { !state.hasColor(0, it) }
            else -> emptyList()
        }
        return listOf(BankrollAction.Roll) + builds.map { BankrollAction.Build(it) } + sells.map { BankrollAction.Sell(it) }
    }

    /** Everything that can be exchanged with [player]. */
    fun swaps(state: BankrollState, player: Int = 1): List<BankrollAction.Swap> {
        val mine = state.owner.indices.filter { state.owner[it] == 0 }
        val theirs = state.owner.indices.filter { state.owner[it] == player }
        return mine.flatMap { give -> theirs.map { BankrollAction.Swap(give, it) } }
    }

    /** How somebody plays. */
    internal class Style(
        /** What they keep when they build. */
        val reserve: Int,
        /** Whether they buy cities whose color cannot be theirs, because somebody else has a part of it. */
        val buysSpoiled: Boolean,
        /** Whether they sell such cities in order to build elsewhere. */
        val sellsToBuild: Boolean,
        /** They pay to leave the jail while there are more free squares than that. */
        val bail: Int
    ) {
        companion object {
            /** What wins most often among many ways to play that were tried. */
            val GOOD = Style(0, buysSpoiled = false, sellsToBuild = true, bail = 99)
            val SIMPLE = Style(100, buysSpoiled = true, sellsToBuild = false, bail = 14)
        }
    }

    /** One game at a time, from the same state. */
    internal class Table(
        private val from: BankrollState,
        private val facts: BankrollFacts,
        private val styles: List<Style> = List(from.players) { if (it == 0) Style.GOOD else Style.SIMPLE }
    ) {
        private val n = from.players
        private val goal = if (from.goal > 0) from.goal else 3000
        private val turns = if (from.turnsLeft > 0) from.turnsLeft else LONG_GAME

        // Of each player.
        private val cash = IntArray(n)
        private val worth = IntArray(n)
        private val at = IntArray(n)
        private val jail = IntArray(n)
        private val isOut = BooleanArray(n)
        private val dice = LongArray(n)
        private val events = LongArray(n)
        /** How many squares of each group they have; the last one is for the public ones. */
        private val held = IntArray(n * GROUPS)

        // Of each square.
        private val owner = IntArray(SQUARES)
        private val buildings = IntArray(SQUARES)
        private val rent = IntArray(SQUARES)

        // What does not change.
        private val group = IntArray(SQUARES) { i -> Bankroll.squares[i].run { if (kind == Bankroll.Kind.PUBLIC) GROUPS - 1 else this.group } }
        private val members = Array(GROUPS) { g -> (0 until SQUARES).filter { group[it] == g }.toIntArray() }
        private val price = IntArray(SQUARES) { facts[it].price }
        private val building = IntArray(SQUARES) { facts[it].building }
        private val extras = IntArray(SQUARES * 4) { if (it % 4 == 0) 0 else facts[it / 4].extras[it % 4 - 1] }
        private val base = IntArray(SQUARES) { baseRent(it) }
        /** What the screen adds to the rent that is computed here. */
        private val bonus = IntArray(SQUARES)

        private val startWorth = IntArray(n) { from.worth(it, facts) }
        private val startHeld = IntArray(n * GROUPS)
        private val startRent = IntArray(SQUARES)
        private var winner = -1

        init {
            for (i in 0 until SQUARES) if (from.owner[i] >= 0 && group[i] >= 0) startHeld[from.owner[i] * GROUPS + group[i]]++
            reset(0)
            for (i in 0 until SQUARES) if (owner[i] >= 0) {
                if (from.shown[i] > 0) bonus[i] = from.shown[i] - rentOf(i)
                startRent[i] = rentOf(i)
            }
        }

        /** The rent of a square alone. */
        private fun baseRent(i: Int): Int {
            val shown = from.shown[i]
            val player = from.owner[i]
            if (shown <= 0 || player < 0) return facts[i].rent
            if (group[i] == GROUPS - 1) return shown / from.owner.indices.count { from.owner[it] == player && group[it] == GROUPS - 1 }
            return if (from.hasColor(player, i)) facts[i].rent else shown
        }

        private fun rentOf(i: Int): Int {
            val g = group[i]
            val count = held[owner[i] * GROUPS + g]
            if (g == GROUPS - 1) return base[i] * count + bonus[i]
            val alone = if (count == members[g].size) (base[i] * facts.fullColor).roundToInt() else base[i]
            return alone + extras[i * 4 + buildings[i]] + bonus[i]
        }

        private fun reset(seed: Long) {
            from.cash.copyInto(cash)
            startWorth.copyInto(worth)
            from.at.copyInto(at)
            from.jail.copyInto(jail)
            from.owner.copyInto(owner)
            from.buildings.copyInto(buildings)
            startRent.copyInto(rent)
            startHeld.copyInto(held)
            isOut.fill(false)
            winner = -1
            for (p in 0 until n) {
                dice[p] = mix(seed * 64 + 2 * p + 1)
                events[p] = mix(seed * 64 + 2 * p + 2)
            }
        }

        private fun mix(x: Long): Long {
            var z = x * -7046029254386353131L
            z = (z xor (z ushr 30)) * -4658895280553007687L
            z = (z xor (z ushr 27)) * -7723592293110705685L
            return (z xor (z ushr 31)) or 1L
        }

        /** From 0 until [limit]. */
        private fun next(of: LongArray, p: Int, limit: Int): Int {
            var x = of[p]
            x = x xor (x ushr 12)
            x = x xor (x shl 25)
            x = x xor (x ushr 27)
            of[p] = x
            return (((x * 2685821657736338717L) ushr 33) * limit ushr 31).toInt()
        }

        /** @return my part of the victory */
        fun play(action: BankrollAction, seed: Long): Float {
            reset(seed)
            when (action) {
                BankrollAction.Roll -> roll(0)
                BankrollAction.Buy -> buy(0, at[0])
                BankrollAction.Pass -> Unit
                is BankrollAction.Build -> {
                    build(0, action.square)
                    develop(0)
                    roll(0)
                }
                is BankrollAction.Sell -> {
                    sell(0, action.square)
                    sellIfNeeded(0)
                    develop(0)
                    roll(0)
                }
                BankrollAction.PayBail -> {
                    earn(0, -Bankroll.BAIL)
                    jail[0] = 0
                }
                BankrollAction.StayInJail -> jail[0] = maxOf(0, (if (jail[0] > 0) jail[0] else Bankroll.JAIL_TURNS) - 1)
                is BankrollAction.Swap -> swap(action.give, action.take)
            }
            var left = turns
            var p = 1
            while (winner < 0 && left > 0) {
                if (p == n) {
                    p = 0
                    left--
                    continue
                }
                turn(p++)
            }
            if (winner >= 0) return if (winner == 0) 1f else 0f
            var best = 0
            var ties = 1
            for (q in 1 until n) if (!isOut[q]) {
                if (isOut[best] || worth[q] > worth[best]) {
                    best = q
                    ties = 1
                } else if (worth[q] == worth[best]) ties++
            }
            return if (!isOut[0] && worth[0] == worth[best]) 1f / ties else 0f
        }

        private fun turn(p: Int) {
            if (isOut[p]) return
            if (jail[p] > 0) {
                // Early in the game, there are still squares to buy.
                if (jail[p] == Bankroll.JAIL_TURNS && cash[p] > Bankroll.BAIL + 250 && owner.count { it < 0 } > styles[p].bail) {
                    earn(p, -Bankroll.BAIL)
                    jail[p] = 0
                } else jail[p]--
                return
            }
            sellIfNeeded(p)
            develop(p)
            roll(p)
        }

        private fun develop(p: Int) {
            for (g in GROUPS - 2 downTo 0) if (held[p * GROUPS + g] == members[g].size) for (i in members[g]) {
                while (buildings[i] < Bankroll.MAX_BUILDINGS) {
                    if (cash[p] - building[i] >= styles[p].reserve) build(p, i)
                    else if (!styles[p].sellsToBuild || !sellUseless(p)) break
                }
            }
        }

        private fun sellUseless(p: Int): Boolean {
            for (i in 0 until SQUARES) if (owner[i] == p && group[i] < GROUPS - 1 && isSpoiled(p, i)) {
                sell(p, i)
                return winner < 0
            }
            return false
        }

        private fun isSpoiled(p: Int, i: Int): Boolean {
            for (other in members[group[i]]) if (owner[other] >= 0 && owner[other] != p) return true
            return false
        }

        private fun wants(p: Int, i: Int): Boolean {
            if (cash[p] < price[i]) return false
            if (styles[p].buysSpoiled || group[i] == GROUPS - 1 || !isSpoiled(p, i)) return true
            // Is somebody else about to have them all?
            var rival = -1
            for (other in members[group[i]]) if (other != i) rival = if (rival == -1 || rival == owner[other]) owner[other] else -2
            return rival >= 0
        }

        private fun sellIfNeeded(p: Int) {
            var risk = 0
            for (die in 1..6) {
                val i = (at[p] + die) % SQUARES
                if (owner[i] >= 0 && owner[i] != p) risk = maxOf(risk, rent[i])
            }
            while (cash[p] - risk < Bankroll.LOWEST_CASH) {
                var worst = -1
                var least = Int.MAX_VALUE
                for (i in 0 until SQUARES) if (owner[i] == p) {
                    val value = rent[i] + if (held[p * GROUPS + group[i]] == members[group[i]].size) 1000 else 0
                    if (value < least) {
                        least = value
                        worst = i
                    }
                }
                sell(p, if (worst < 0) return else worst)
            }
        }

        private fun roll(p: Int) {
            while (winner < 0) {
                val die = next(dice, p, 6) + 1
                val to = at[p] + die
                at[p] = to % SQUARES
                if (to >= SQUARES) earn(p, Bankroll.SALARY)
                land(p)
                if (die < 6 || jail[p] > 0 || isOut[p]) return
            }
        }

        private fun land(p: Int) {
            val i = at[p]
            if (group[i] >= 0) {
                val other = owner[i]
                if (other < 0) {
                    if (wants(p, i)) buy(p, i)
                } else if (other != p) {
                    earn(other, rent[i])
                    earn(p, -rent[i])
                }
                return
            }
            when (Bankroll.squares[i].kind) {
                Bankroll.Kind.JAIL -> jail[p] = Bankroll.JAIL_TURNS
                Bankroll.Kind.CHANCE -> when (next(events, p, 3)) {
                    0 -> earn(p, GIFT)
                    1 -> for (q in 0 until n) if (q != p && !isOut[q]) {
                        earn(q, FINE)
                        earn(p, -FINE)
                    }
                    else -> {
                        val to = at[p] + 1 + next(events, p, SQUARES - 1)
                        at[p] = to % SQUARES
                        if (to >= SQUARES) earn(p, Bankroll.SALARY)
                        land(p)
                    }
                }
                Bankroll.Kind.AUCTION -> {
                    val q = (p + 1) % n
                    if (!isOut[q]) {
                        earn(p, Bankroll.AUCTION_BONUS)
                        earn(q, Bankroll.AUCTION_BONUS)
                    }
                }
                else -> Unit
            }
        }

        private fun earn(p: Int, amount: Int) {
            if (winner >= 0 || isOut[p]) return
            cash[p] += amount
            worth[p] += amount
            check(p)
        }

        private fun check(p: Int) {
            if (worth[p] >= goal) winner = p
            if (cash[p] >= Bankroll.LOWEST_CASH && worth[p] > 0) return
            isOut[p] = true
            for (i in 0 until SQUARES) if (owner[i] == p) {
                owner[i] = -1
                buildings[i] = 0
                bonus[i] = 0
            }
            for (g in 0 until GROUPS) held[p * GROUPS + g] = 0
            var last = -1
            for (q in 0 until n) if (!isOut[q]) last = if (last == -1) q else -2
            if (last >= 0) winner = last
        }

        private fun give(i: Int, p: Int) {
            val before = owner[i]
            if (before >= 0) held[before * GROUPS + group[i]]--
            owner[i] = p
            if (p >= 0) held[p * GROUPS + group[i]]++
            for (other in members[group[i]]) if (owner[other] >= 0) rent[other] = rentOf(other)
        }

        private fun buy(p: Int, i: Int) {
            cash[p] -= price[i]
            give(i, p)
        }

        private fun build(p: Int, i: Int) {
            cash[p] -= building[i]
            buildings[i]++
            rent[i] = rentOf(i)
        }

        private fun sell(p: Int, i: Int) {
            val value = price[i] + buildings[i] * building[i]
            buildings[i] = 0
            give(i, -1)
            cash[p] += Bankroll.salePrice(value)
            worth[p] -= value - Bankroll.salePrice(value)
            check(p)
        }

        private fun swap(mine: Int, theirs: Int) {
            val q = owner[theirs]
            val difference = price[theirs] + buildings[theirs] * building[theirs] - price[mine] - buildings[mine] * building[mine]
            give(mine, q)
            give(theirs, 0)
            worth[0] += difference
            worth[q] -= difference
            earn(0, Bankroll.AUCTION_BONUS)
            earn(q, Bankroll.AUCTION_BONUS)
        }
    }

    private companion object {
        const val SQUARES = 28
        const val GROUPS = 9
        /** Turns to play when there is no limit. */
        const val LONG_GAME = 60
        /** On "?": the real amounts are not known. */
        const val GIFT = 100
        const val FINE = 50
    }
}
