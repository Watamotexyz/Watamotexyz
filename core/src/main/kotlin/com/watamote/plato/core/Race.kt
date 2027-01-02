package com.watamote.plato.core

import kotlin.math.sqrt

/**
 * Compares choices by playing the same games with each of them, on several threads. Those that cannot
 * be the best any more are left out, and it stops as soon as only one is left and its chance is known.
 */
internal class Race(private val size: Int) {
    /** Where a thread plays its games. */
    fun interface Table {
        /** @return my part of the victory */
        fun play(choice: Int, game: Int): Float
    }

    private val all = Score()
    /** Those that can still be the best one. */
    private val isIn = BooleanArray(size) { true }
    @Volatile private var isOver = false

    private inner class Score {
        val wins = FloatArray(size)
        /** Squares of the differences with the first choice. */
        val gaps = FloatArray(size)
        val played = IntArray(size)

        fun add(i: Int, won: Float, first: Float) {
            wins[i] += won
            gaps[i] += (won - first) * (won - first)
            played[i]++
        }
    }

    /** To win the game after that, from 0 to 1. */
    fun chance(i: Int) = if (all.played[i] == 0) 0f else all.wins[i] / all.played[i]

    /** How much luck there is in its difference with the first choice. */
    fun doubt(i: Int) = if (all.played[i] == 0) 1f else sqrt(all.gaps[i]) / all.played[i]

    /** @param games for each choice, when there is enough time */
    fun run(budget: Budget, games: Int, threads: Int, newTable: () -> Table) {
        fun play(number: Int) {
            val table = newTable()
            val mine = Score()
            var game = number
            while (game < games && !isOver) {
                repeat(ROUND) {
                    var first = 0f
                    for (i in 0 until size) {
                        if (!isIn[i]) continue
                        val won = table.play(i, game)
                        if (i == 0) first = won
                        mine.add(i, won, first)
                    }
                    game += threads
                }
                add(mine)
                if (budget.isOver) break
            }
        }
        val others = (1 until threads).map { number -> Thread { play(number) }.apply { priority = Thread.currentThread().priority; start() } }
        play(0)
        others.forEach { it.join() }
    }

    @Synchronized private fun add(s: Score) {
        for (i in 0 until size) {
            all.wins[i] += s.wins[i]
            all.gaps[i] += s.gaps[i]
            all.played[i] += s.played[i]
            s.wins[i] = 0f
            s.gaps[i] = 0f
            s.played[i] = 0
        }
        if (all.played[0] < ENOUGH) return
        val best = isIn.indices.filter { isIn[it] }.maxByOrNull { chance(it) }!!
        // The first one stays, to compare with.
        for (i in 1 until size) if (i != best && chance(best) - chance(i) > SURE * (doubt(i) + doubt(best))) isIn[i] = false
        if ((1 until size).none { it != best && isIn[it] } && (best == 0 || chance(best) - chance(0) > SURE * doubt(best))) isOver = true
    }

    private companion object {
        const val ROUND = 64
        const val ENOUGH = 1000
        const val SURE = 4f
    }
}
