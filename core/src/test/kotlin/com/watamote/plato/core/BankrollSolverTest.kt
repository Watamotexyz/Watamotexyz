package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.stream.IntStream
import kotlin.random.Random

class BankrollSolverTest {
    private val facts = BankrollFacts()
    private val solver = BankrollSolver(facts)
    private val choice = listOf(BankrollAction.Buy, BankrollAction.Pass)

    private fun square(name: String) = Bankroll.squares.indexOfFirst { it.name == name }

    private fun state(cash: List<Int>, at: List<String>, mine: List<String>, theirs: List<String>, turns: Int, buildings: Map<String, Int> = emptyMap()) = BankrollState(
        cash.toIntArray(), IntArray(at.size) { square(at[it]) },
        IntArray(Bankroll.count) { i -> Bankroll.squares[i].name.let { if (it in mine) 0 else if (it in theirs) 1 else -1 } },
        IntArray(Bankroll.count) { buildings[Bankroll.squares[it].name] ?: 0 }, turnsLeft = turns
    )

    private fun best(state: BankrollState, actions: List<BankrollAction>) = solver.compare(state, actions, Budget.ofMillis(10_000))[0].action

    /** The game of the user, on 26 turns. */
    private val mine = listOf("DELHI", "MADRID", "TORONTO", "RIYADH", "DUBAI")
    private val theirs = listOf("CAIRO", "MOSCOW", "SYDNEY", "BEIJING")

    @Test
    fun buysWhatCompletesAColor() {
        for (cash in listOf(100, 250, 600)) {
            val choices = solver.compare(state(listOf(cash, 65), listOf("RIO", "BEIJING"), mine, theirs, 26), choice, Budget.ofMillis(10_000))
            assertEquals("with $cash", BankrollAction.Buy, choices[0].action)
            assertTrue("with $cash", choices[0].chance > choices[1].chance + 0.05f)
        }
        // The first cities, when everything is still possible.
        assertEquals(BankrollAction.Buy, best(state(listOf(1000, 1050), listOf("DELHI", "START"), emptyList(), emptyList(), 30), choice))
    }

    @Test
    fun knowsTheChancesWithoutAChoice() {
        val even = state(listOf(1000, 1000), listOf("START", "START"), emptyList(), emptyList(), 30)
        assertEquals(0.5f, solver.compare(even, listOf(BankrollAction.Roll), Budget.ofMillis(10_000)).single().chance, 0.15f)
    }

    @Test
    fun buildsOnACompleteColor() {
        val s = state(listOf(400, 300), listOf("START", "BEIJING"), mine + "RIO", theirs, 20)
        val actions = solver.beforeRolling(s)
        assertEquals(3, actions.size)
        assertTrue(best(s, actions) is BankrollAction.Build)
        // Nothing to build without the whole color, or without money.
        assertEquals(listOf(BankrollAction.Roll), solver.beforeRolling(state(listOf(400, 300), listOf("START", "BEIJING"), mine, theirs, 20)))
        assertTrue(solver.beforeRolling(state(listOf(20, 300), listOf("START", "BEIJING"), mine + "RIO", theirs, 20)).none { it is BankrollAction.Build })
    }

    @Test
    fun sellsBeforeBeingRuined() {
        // Any of the brown cities, just ahead, would leave me with less than -$500.
        val cities = listOf("DELHI", "MADRID", "TORONTO", "RIYADH", "PARIS", "LONDON", "TOKYO")
        fun with(cash: Int) = state(listOf(cash, 300), listOf("RIYADH", "START"), cities, listOf("SYDNEY", "BEIJING", "DUBAI"), 20)
        assertTrue(best(with(-400), solver.beforeRolling(with(-400))) is BankrollAction.Sell)
        // Nothing to fear: no need to think about it.
        assertEquals(listOf(BankrollAction.Roll), solver.beforeRolling(with(300)))
    }

    @Test
    fun exchangesForAWholeColor() {
        val s = state(listOf(300, 300), listOf("AUCTION", "START"), listOf("RIO", "MADRID", "SYDNEY", "BEIJING"), listOf("DUBAI", "CAIRO", "TORONTO"), 20)
        val swap = best(s, solver.swaps(s)) as BankrollAction.Swap
        assertEquals(square("DUBAI"), swap.take)
        assertTrue(swap.give == square("RIO") || swap.give == square("MADRID"))
    }

    /** The rules, written once more in another way, with a player who follows the advice. */
    private class Referee(val facts: BankrollFacts, val random: Random, val advised: Int) {
        val cash = intArrayOf(1000, 1050)
        val at = intArrayOf(0, 0)
        val jail = intArrayOf(0, 0)
        val owner = IntArray(Bankroll.count) { -1 }
        val buildings = IntArray(Bankroll.count)
        val solver = BankrollSolver(facts)
        var out = -1

        fun seenBy(p: Int, turns: Int): BankrollState {
            val order = intArrayOf(p, 1 - p)
            return BankrollState(
                IntArray(2) { cash[order[it]] }, IntArray(2) { at[order[it]] }, IntArray(Bankroll.count) { if (owner[it] < 0) -1 else order.indexOf(owner[it]) },
                buildings.copyOf(), IntArray(Bankroll.count), IntArray(2) { jail[order[it]] }, turns
            )
        }

        fun ask(p: Int, turns: Int, actions: List<BankrollAction>) = solver.compare(seenBy(p, turns), actions, Budget.ofMillis(5000), 300)[0].action
        fun rent(i: Int) = seenBy(owner[i], 1).rent(i, facts)
        fun worth(p: Int) = seenBy(p, 1).worth(0, facts)
        fun pay(p: Int, q: Int, amount: Int) {
            cash[p] -= amount
            cash[q] += amount
        }

        fun turn(p: Int, turns: Int) {
            if (jail[p] > 0) {
                val pays = if (p == advised) jail[p] == 3 && ask(p, turns, listOf(BankrollAction.PayBail, BankrollAction.StayInJail)) == BankrollAction.PayBail
                else jail[p] == 3 && cash[p] > 400 && owner.count { it < 0 } > 14
                if (pays) cash[p] -= 150
                jail[p] = if (pays) 0 else jail[p] - 1
                return
            }
            while (p == advised) {
                val actions = solver.beforeRolling(seenBy(p, turns))
                val action = if (actions.size == 1) BankrollAction.Roll else ask(p, turns, actions)
                if (action is BankrollAction.Build) {
                    cash[p] -= facts[action.square].building
                    buildings[action.square]++
                } else if (action is BankrollAction.Sell) {
                    cash[p] += (facts[action.square].price + buildings[action.square] * facts[action.square].building) * 4 / 5
                    buildings[action.square] = 0
                    owner[action.square] = -1
                } else break
            }
            if (p != advised) for (i in owner.indices.reversed()) while (owner[i] == p && seenBy(p, 1).hasColor(0, i) && buildings[i] < 3 && cash[p] - facts[i].building >= 100) {
                cash[p] -= facts[i].building
                buildings[i]++
            }
            do {
                val die = 1 + random.nextInt(6)
                walk(p, die, turns)
            } while (die == 6 && jail[p] == 0 && !isOver())
        }

        fun walk(p: Int, steps: Int, turns: Int) {
            at[p] += steps
            if (at[p] >= Bankroll.count) cash[p] += 200
            at[p] %= Bankroll.count
            val i = at[p]
            val square = Bankroll.squares[i]
            when {
                square.isForSale && owner[i] == 1 - p -> pay(p, 1 - p, rent(i))
                square.isForSale && owner[i] < 0 && cash[p] >= facts[i].price -> {
                    if (p != advised || ask(p, turns, listOf(BankrollAction.Buy, BankrollAction.Pass)) == BankrollAction.Buy) {
                        cash[p] -= facts[i].price
                        owner[i] = p
                    }
                }
                square.kind == Bankroll.Kind.JAIL -> jail[p] = 3
                square.kind == Bankroll.Kind.AUCTION -> for (q in 0..1) cash[q] += 100
                square.kind == Bankroll.Kind.CHANCE -> when (random.nextInt(3)) {
                    0 -> cash[p] += 100
                    1 -> pay(p, 1 - p, 50)
                    else -> walk(p, 1 + random.nextInt(27), turns)
                }
            }
        }

        fun isOver() = (0..1).any { worth(it) >= 3000 || cash[it] < -500 || worth(it) <= 0 }

        /** @return who won, or -1 */
        fun play(): Int {
            for (turns in 30 downTo 1) for (p in 0..1) {
                turn(p, turns)
                if (isOver()) return if (cash[0] < -500 || worth(0) <= 0) 1 else if (cash[1] < -500 || worth(1) <= 0) 0 else if (worth(0) > worth(1)) 0 else 1
            }
            return if (worth(0) == worth(1)) -1 else if (worth(0) > worth(1)) 0 else 1
        }
    }

    @Test
    fun winsMoreOftenWithTheAdvice() {
        val games = 600
        val points = IntStream.range(0, games).parallel().map { g ->
            val advised = g % 2
            when (Referee(facts, Random(g), advised).play()) { advised -> 2; -1 -> 1; else -> 0 }
        }.sum()
        val share = points / 2f / games
        println("wins ${"%.1f".format(share * 100)} % of the games against somebody who buys everything")
        assertTrue("$share", share > 0.54f)
    }
}
