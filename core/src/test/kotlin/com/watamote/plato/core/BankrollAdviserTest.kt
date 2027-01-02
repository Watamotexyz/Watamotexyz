package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BankrollAdviserTest {
    private val facts = BankrollFacts()
    /** With enough time even when other tests are running: less of it leads to less bold advice. */
    private val adviser = BankrollAdviser(facts, quickMs = 3000)
    private val none = IntArray(Bankroll.count)

    private fun square(name: String) = Bankroll.squares.indexOfFirst { it.name == name }
    private fun owners(vararg names: List<String>) = IntArray(Bankroll.count) { i -> names.indexOfFirst { Bankroll.squares[i].name in it } }
    private fun budget() = Budget.ofMillis(10_000)

    /** The game of the user, on 26 turns. */
    private val mine = listOf("DELHI", "MADRID", "TORONTO", "RIYADH", "DUBAI")
    private val theirs = listOf("CAIRO", "MOSCOW", "SYDNEY", "BEIJING")

    private fun sight(
        cash: List<Int>, at: List<Int>, owner: IntArray, turns: Int, shown: IntArray = none, offer: BankrollOffer? = null, worth: List<Int> = cash
    ) = BankrollSight(
        BankrollGrid(426f, 1f, 1f), IntArray(2), cash.toIntArray(), worth.toIntArray(), at.toIntArray(), owner, shown, turns, 3000, offer, null
    )

    @Test
    fun tellsWhatToDoWithACity() {
        fun advice(name: String, cash: Int) =
            adviser.offer(BankrollState(intArrayOf(cash, 465), intArrayOf(square(name), 19), owners(mine - name, theirs - name), turnsLeft = 22), budget())
        val rio = advice("RIO", 460)
        assertEquals(BankrollAction.Buy, rio.action)
        assertEquals(BankrollAdvice.Why.COMPLETES, rio.why)
        assertTrue(rio.chance > rio.otherwise!! + 0.05f)
        // They have CAIRO: no way to have the three blue ones.
        val madrid = advice("MADRID", 460)
        assertEquals(BankrollAction.Pass, madrid.action)
        assertEquals(BankrollAdvice.Why.SPOILED, madrid.why)
    }

    @Test
    fun tellsWhatTheDieBrings() {
        val state = BankrollState(intArrayOf(210, 465), intArrayOf(square("NEW YORK"), 19), owners(mine, theirs + "HARBOR"), turnsLeft = 22)
        val advice = adviser.roll(state, budget())
        assertEquals(BankrollAction.Roll, advice.action)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), advice.landings.map { it.square })
        assertEquals(
            listOf(BankrollLanding.What.NOTHING, BankrollLanding.What.BUY, BankrollLanding.What.NOTHING), advice.landings.take(3).map { it.what }
        )
        assertEquals(BankrollLanding.What.RENT, advice.landings[4].what)
        assertEquals(50, advice.landings[4].rent)
        // $200 more on the way make it possible to buy there; without them, DUBAI is too expensive.
        val poor = BankrollState(intArrayOf(210, 465), intArrayOf(square("RIYADH"), 0), owners(mine - "DUBAI", theirs - "BEIJING"), turnsLeft = 22)
        assertEquals(BankrollLanding.What.TOO_EXPENSIVE, adviser.roll(poor, budget()).landings[3].what)
    }

    @Test
    fun saysToBuildThenToRoll() {
        fun advice(cash: Int) = adviser.roll(BankrollState(intArrayOf(cash, 300), intArrayOf(0, 19), owners(mine + "RIO", theirs), turnsLeft = 20), budget())
        assertTrue(advice(400).action is BankrollAction.Build)
        // Without money, at most sells something in order to build.
        assertFalse(advice(20).action is BankrollAction.Build)
    }

    @Test
    fun choosesWhatToExchange() {
        val state = BankrollState(
            intArrayOf(300, 300), intArrayOf(Bankroll.AUCTION, 0), owners(listOf("RIO", "MADRID", "SYDNEY", "BEIJING"), listOf("DUBAI", "CAIRO", "TORONTO")), turnsLeft = 20
        )
        val advice = adviser.auction(state, budget())!!
        assertTrue((advice.action as BankrollAction.Swap).give in listOf(square("RIO"), square("MADRID")))
        assertTrue(square("DUBAI") in advice.accept)
        assertEquals(null, adviser.auction(BankrollState(intArrayOf(300, 300), intArrayOf(Bankroll.AUCTION, 0), turnsLeft = 20), budget()))
    }

    @Test
    fun remembersWhatPawnsHide() {
        val tracker = BankrollTracker(BankrollFacts())
        val owner = owners(mine, theirs)
        tracker.update(sight(listOf(35, 65), listOf(20, 19), owner, 26, IntArray(Bankroll.count) { if (owner[it] >= 0) 40 else 0 }))
        val hidden = owner.copyOf().also { it[square("DUBAI")] = BankrollSight.HIDDEN }
        val state = tracker.update(sight(listOf(35, 65), listOf(-1, 20), hidden, 25))
        assertEquals(0, state.owner[square("DUBAI")])
        assertEquals(40, state.shown[square("DUBAI")])
        assertEquals(20, state.at[0])
        // Another game: nobody has anything.
        assertEquals(-1, tracker.update(sight(listOf(1000, 1050), listOf(0, 0), hidden, 30)).owner[square("DUBAI")])
    }

    @Test
    fun learnsPricesAndRents() {
        val known = BankrollFacts()
        val tracker = BankrollTracker(known)
        val card = BankrollFacts.Card(130, 12, 60, listOf(40, 110, 220))
        tracker.update(sight(listOf(1000, 1050), listOf(3, 0), owners(emptyList(), emptyList()), 30, offer = BankrollOffer(3, card, Area(0, 0, 1, 1), Area(0, 0, 1, 1))))
        assertEquals(card, known[3])
        assertTrue(tracker.hasLearned)
        assertFalse(tracker.hasLearned)
        // A rent written on the board, and the price of a public square, which is a part of what its owner is worth.
        val owner = owners(listOf("ZURICH", "HARBOR"))
        tracker.update(sight(listOf(500, 1050), listOf(3, 0), owner, 29, none.copyOf().also { it[15] = 40 }, worth = listOf(500 + 250 + 180, 1050)))
        assertEquals(40, known[15].rent)
        assertEquals(180, known[4].price)
        // A whole color: how many times more it brings.
        val both = owners(listOf("ZURICH", "HARBOR", "RIYADH"))
        val rents = none.copyOf().also { it[15] = 120; it[16] = 105 }
        val state = tracker.update(sight(listOf(300, 1050), listOf(3, 0), both, 28, rents, worth = listOf(300 + 500 + 180, 1050)))
        assertEquals(3f, known.fullColor, 0.01f)
        assertEquals(0, state.buildings[15])
        assertTrue(tracker.hasLearned)

        val saved = BankrollFacts.load(known.save())
        for (i in 0 until Bankroll.count) assertEquals(known[i], saved[i])
        assertEquals(3f, saved.fullColor, 0.01f)
        assertEquals(known.save(), saved.save())
    }

    @Test
    fun countsBuildings() {
        val known = BankrollFacts()
        val tracker = BankrollTracker(known)
        val owner = owners(listOf("RIO", "DELHI"))
        fun update(turns: Int, delhi: Int) = tracker.update(
            sight(listOf(500, 1050), listOf(5, 0), owner, turns, none.copyOf().also { it[1] = 20; it[2] = delhi }, worth = listOf(700, 1050))
        )
        assertEquals(0, update(29, 20).buildings[2])
        assertEquals(1, update(28, 50).buildings[2])
        assertEquals(3, update(27, 180).buildings[2])
    }
}
