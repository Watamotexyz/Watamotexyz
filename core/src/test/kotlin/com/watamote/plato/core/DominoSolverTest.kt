package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.stream.IntStream
import kotlin.random.Random

class DominoSolverTest {
    private fun hand(vararg tiles: String) = tiles.fold(0) { m, t -> m or (1 shl tile(t)) }

    private fun tile(name: String) = Domino.tile(name[0] - '0', name[2] - '0')

    @Test
    fun chain() {
        var c = DominoChain.EMPTY.play(tile("5-5"), 0)
        assertEquals(10, c.sum)
        c = c.play(tile("5-0"), 0)
        assertEquals(10, c.sum)
        // The sides of the spinner open once it is surrounded.
        assertEquals(DominoChain.NONE, c.at(2, true))
        c = c.play(tile("5-4"), 1)
        assertEquals(4, c.sum)
        assertEquals(DominoChain.NONE, c.at(2, false))
        assertEquals(5, c.at(2, true))
        c = c.play(tile("5-1"), 2)
        assertEquals(5, c.sum)
        c = c.play(tile("4-4"), 1)
        assertEquals(9, c.sum)
        assertEquals(hand("0-0", "0-1", "0-2", "0-3", "0-4", "0-5", "0-6", "1-4", "2-4", "3-4", "4-4", "4-5", "4-6"), c.playable(false))
    }

    /** The end of a round, when nothing can be drawn any more. */
    private fun ending(random: Random, isFives: Boolean, size: Int): DominoRound {
        while (true) {
            val tiles = (0 until Domino.TILES).shuffled(random)
            val r = DominoRound(isFives, 50)
            for (i in 0 until 14) r.hands[i / 7] = r.hands[i / 7] or (1 shl tiles[i])
            for (i in 14 until 28) r.stock[r.stockEnd++] = tiles[i]
            for (p in 0..1) r.scores[p] = random.nextInt(49).let { if (isFives) it / 5 * 5 else it }
            val moves = IntArray(200)
            while (!r.isOver && (r.stockAt < r.stockEnd || r.turn == 1 || Integer.bitCount(r.hands[0] or r.hands[1]) > size)) r.play(moves[random.nextInt(r.moves(moves))])
            if (!r.isOver) return r
        }
    }

    /** Tries everything. */
    private fun best(r: DominoRound, match: DominoMatch): Float {
        if (r.isOver) return match.chance(r.scores[0], r.scores[1])
        return after(r, match).let { all -> if (r.turn == 0) all.values.max() else all.values.min() }
    }

    private fun after(r: DominoRound, match: DominoMatch): Map<Int, Float> {
        val moves = IntArray(200)
        val n = r.moves(moves)
        return (0 until n).associate { i ->
            moves[i] to best(DominoRound(r.isFives, 50).also { it.copyFrom(r); it.play(moves[i]) }, match)
        }
    }

    @Test
    fun endgame() {
        for (isFives in listOf(false, true)) for (seed in 1..150) {
            val r = ending(Random(seed), isFives, 9)
            val s = DominoState(r.hands[0], r.played, r.chain, Integer.bitCount(r.hands[1]), 0, r.scores[0], r.scores[1], 50, isFives)
            val a = DominoSolver(1).advise(s, Budget.ofMillis(5000))!!
            assertTrue(a.isSure)
            val all = after(r, DominoMatch(50, s.mode))
            val most = all.values.max()
            assertEquals("fives $isFives, $seed", most, a.best.chance, 1e-5f)
            assertEquals("fives $isFives, $seed", most, all.getValue(a.best.tile * 4 + a.best.end), 1.1e-4f)
        }
    }

    /** What they had to draw or to pass on limits what they have. */
    @Test
    fun lacks() {
        val hand = hand("0-0", "0-1", "1-1")
        val played = hand("6-6", "6-5", "5-5")
        val lacks = listOf(DominoLack(setOf(5, 6), 4), DominoLack(setOf(3), 2))
        val dealer = DominoDealer(DominoState(hand, played, DominoChain.EMPTY.play(tile("6-6"), 0), 5, 12, lacks = lacks))
        val r = DominoRound(false, 50)
        for (seed in 1L..500L) {
            dealer.deal(r, Luck(seed))
            assertEquals(5, Integer.bitCount(r.hands[1]))
            assertEquals(0, r.hands[1] and (hand or played))
            assertTrue(Integer.bitCount(r.hands[1] and lacks[0].allowed) >= 4)
            assertTrue(Integer.bitCount(r.hands[1] and lacks[1].allowed) >= 2)
            val stock = (0 until r.stockEnd).fold(0) { m, i -> m or (1 shl r.stock[i]) }
            assertEquals(12, Integer.bitCount(stock))
            assertEquals(0, stock and (r.hands[1] or hand or played))
        }
    }

    @Test
    fun clearCases() {
        val solver = DominoSolver()
        fun state(hand: Int, chain: DominoChain, played: Int, theirs: Int, boneyard: Int, isFives: Boolean = false, score: Int = 0) =
            DominoState(hand, played, chain, theirs, boneyard, score, 0, 50, isFives)
        val line = DominoChain.EMPTY.play(tile("2-3"), 0).play(tile("3-3"), 1)
        // Nothing goes there.
        assertNull(solver.advise(state(hand("4-4", "0-5"), line, hand("2-3", "3-3"), 6, 14), Budget.ofMillis(100)))
        // One tile only.
        assertEquals(tile("3-6"), solver.advise(state(hand("4-4", "0-5", "3-6"), line, hand("2-3", "3-3"), 6, 14), Budget.ofMillis(100))!!.best.tile)
        // 15 points at once win the game: 6-6 and 3.
        val fives = DominoChain.EMPTY.play(tile("3-6"), 0)
        val a = solver.advise(state(hand("6-6", "6-5", "3-1", "3-3"), fives, hand("3-6"), 6, 14, isFives = true, score = 35), Budget.ofMillis(200))!!
        assertEquals(tile("6-6"), a.best.tile)
        assertEquals(1f, a.best.chance, 1e-4f)
    }

    @Test
    fun timeLimit() {
        val solver = DominoSolver()
        for (mode in DominoMode.entries) {
            val s = DominoState((1 shl 7) - 1, 0, DominoChain.EMPTY, 7, if (mode == DominoMode.BLOCK) 0 else 14, isFives = mode == DominoMode.FIVES)
            assertEquals(mode, s.mode)
            solver.advise(s, Budget.ofMillis(300), 1_000_000)
            val start = System.nanoTime()
            solver.advise(s, Budget.ofMillis(300), 1_000_000)
            val took = (System.nanoTime() - start) / 1_000_000
            println("$mode: $took ms")
            assertTrue("$took ms", took < 450)
        }
    }

    /** Whole games to 50 against somebody who always plays the heaviest tile, or what gives the most points. */
    private fun winsAgainstGreedy(mode: DominoMode, least: Float) {
        val arenas = List(3) { DominoArena(mode == DominoMode.FIVES, mode == DominoMode.BLOCK) }
        val games = 70
        val wins = IntStream.range(0, 3).parallel().map { t ->
            val player = DominoArena.solver(DominoSolver(1), 2000, 1000)
            (0 until games).sumOf { arenas[t].game(player, DominoArena.GREEDY, it * 3 + t) }
        }.sum()
        println("$mode: $wins wins out of ${3 * games}, longest decision ${arenas.maxOf { it.longest } / 1_000_000} ms")
        assertTrue("$wins", wins > least * 3 * games)
    }

    @Test
    fun winsDraw() = winsAgainstGreedy(DominoMode.DRAW, 0.8f)

    @Test
    fun winsBlock() = winsAgainstGreedy(DominoMode.BLOCK, 0.7f)

    @Test
    fun winsFives() = winsAgainstGreedy(DominoMode.FIVES, 0.55f)
}
