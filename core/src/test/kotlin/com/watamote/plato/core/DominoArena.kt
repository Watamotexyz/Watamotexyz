package com.watamote.plato.core

import kotlin.random.Random

/** Whole games of dominoes between two players, to compare them. */
internal class DominoArena(val isFives: Boolean, val isBlocked: Boolean, val goal: Int = 50) {
    /** Chooses between the [n] first moves of the list; the state is as the player sees it. */
    fun interface Player {
        fun choose(s: DominoState, r: DominoRound, moves: IntArray, n: Int): Int
    }

    val points = ArrayList<Int>()
    var longest = 0L
    var decisions = 0

    /** @return 1 when the first player wins, 0 for the other one */
    fun game(a: Player, b: Player, seed: Int): Int {
        val random = Random(seed)
        val players = arrayOf(a, b)
        val scores = IntArray(2)
        var starter = seed % 2
        while (scores.all { it < goal }) {
            val r = round(players, scores, starter, random)
            points.add(maxOf(r.scores[0] - scores[0], r.scores[1] - scores[1]))
            r.scores.copyInto(scores)
            starter = 1 - starter
        }
        return if (scores[0] > scores[1]) 1 else 0
    }

    private fun round(players: Array<Player>, scores: IntArray, starter: Int, random: Random): DominoRound {
        val tiles = (0 until Domino.TILES).shuffled(random)
        val r = DominoRound(isFives, goal)
        for (i in 0 until 14) r.hands[i / 7] = r.hands[i / 7] or (1 shl tiles[i])
        scores.copyInto(r.scores)
        r.turn = starter
        if (!isBlocked) for (i in 14 until 28) r.stock[r.stockEnd++] = tiles[i]
        val moves = IntArray(200)
        // What each player knows that the other one lacks.
        val lacks = Array(2) { ArrayList<DominoLack>() }
        while (!r.isOver) {
            val me = r.turn
            val n = r.moves(moves)
            val s = DominoState(
                r.hands[me], r.played, r.chain, Integer.bitCount(r.hands[1 - me]), r.stockEnd - r.stockAt, r.scores[me], r.scores[1 - me], goal, isFives,
                lacks[1 - me].toList()
            )
            val start = System.nanoTime()
            val move = if (n == 1) moves[0] else players[me].choose(s, r, moves, n)
            if (n > 1) {
                longest = maxOf(longest, System.nanoTime() - start)
                decisions++
            }
            val stock = r.stockAt
            val other = Integer.bitCount(r.hands[1 - me])
            r.play(move)
            lacks[me].replaceAll { DominoLack(it.values, it.count - if (1 shl (move shr 2) and it.allowed != 0) 1 else 0) }
            if (r.isOver) break
            val ends = (0..3).map { r.chain.at(it, isFives) }.filter { it != DominoChain.NONE }.toSet()
            if (r.turn == me) lacks[1 - me].add(DominoLack(ends, other + r.stockAt - stock))
            // All those they had, and all those they drew but the last one.
            else if (r.stockAt > stock) lacks[1 - me].add(DominoLack(ends, other + r.stockAt - stock - 1))
        }
        return r
    }

    companion object {
        /** The most points, now if they count or else taken out of the hand. */
        val GREEDY = Player { _, r, moves, n ->
            (0 until n).map { moves[it] }.maxByOrNull { move ->
                val sum = if (r.isFives) r.chain.play(move shr 2, move and 3).sum.let { if (it % 5 == 0) it * 100 else 0 } else 0
                sum + Domino.pips(move shr 2)
            }!!
        }
        val RANDOM = Player { s, _, moves, n -> moves[Random(s.hand * 31 + s.played).nextInt(n)] }

        fun habits(h: DominoHabits) = Player { _, r, moves, n -> h.choose(r, moves, n, Luck(0)) }

        fun solver(solver: DominoSolver, millis: Long, most: Int) = Player { s, _, _, _ ->
            solver.advise(s, Budget.ofMillis(millis), most)!!.best.run { tile * 4 + end }
        }
    }
}
