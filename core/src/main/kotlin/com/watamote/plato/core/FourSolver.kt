package com.watamote.plato.core

import java.util.concurrent.atomic.AtomicLong
import java.util.stream.IntStream
import kotlin.math.exp

enum class Outlook { WIN, DRAW, LOSS, UNCLEAR }

/** What to play in a "4 in a row" position. Rows count from the bottom, columns from the left. */
class FourAdvice(
    val column: Int,
    val row: Int,
    /** What happens when nobody makes a mistake from there on; [Outlook.UNCLEAR] when time ran out. */
    val outlook: Outlook,
    /** For a [Outlook.WIN]: how many more pieces of mine it takes, this one included; 0 if unknown. */
    val movesToWin: Int,
    /** The opponent would win right away if this cell were left open. */
    val blocks: Boolean,
    /** Columns that let the opponent win on the very next move. */
    val avoid: List<Int>,
    val nodes: Long
)

/**
 * Plays "4 in a row" without mistakes: every move is worked out to the end of the game. When that
 * leaves nothing to win, it plays the move that people answer wrong the most often.
 *
 * Bit = column * 7 + row; the seventh bit of each column stays empty.
 * @param choiceMs time to choose between moves that are as good as each other
 * @param proof what is already known, which several solvers can share
 * @param isAlone uses only the thread that calls it
 */
class FourSolver(
    private val choiceMs: Long = 1200,
    private val proof: FourProof = FourProof(),
    private val isAlone: Boolean = false
) {
    private val lookAhead = FourLookAhead(18)
    private val nodes = AtomicLong()
    private val habits = ThreadLocal.withInitial { FourLookAhead(12) }

    /**
     * @param budget knowing the best result for sure usually takes much less
     * @return null when the grid is full or already won
     */
    fun advise(mine: Long, theirs: Long, budget: Budget): FourAdvice? {
        val all = mine or theirs
        val possible = possible(all)
        if (possible == 0L || hasFour(mine) || hasFour(theirs)) return null
        nodes.set(0)

        val threats = winningCells(theirs, all) and possible
        val avoid = (0 until COLUMNS).filter { c ->
            val move = possible and columnMask(c)
            move != 0L && winningCells(theirs, all or move) and possible(all or move) != 0L
        }
        fun advice(move: Long, outlook: Outlook, movesToWin: Int = 0): FourAdvice {
            val cell = java.lang.Long.numberOfTrailingZeros(move)
            return FourAdvice(
                cell / 7, cell % 7, outlook, movesToWin,
                blocks = move and threats != 0L, avoid = avoid - cell / 7, nodes = nodes.get()
            )
        }

        val winning = winningCells(mine, all) and possible
        if (winning != 0L) return advice(java.lang.Long.lowestOneBit(winning), Outlook.WIN, 1)

        val moves = moves(if (threats != 0L) threats else possible)
        val outcomes = outcomes(moves.map { mine or it to (all or it) }, budget)
        val unknown = outcomes.any { it == null }
        val best = outcomes.filterNotNull().maxOrNull()
        return when {
            best == 1 -> {
                val (move, movesToWin) = quickest(theirs, all, moves.filterIndexed { i, _ -> outcomes[i] == 1 }, budget)
                advice(move, Outlook.WIN, movesToWin)
            }
            unknown -> {
                val open = moves.filterIndexed { i, _ -> outcomes[i] != -1 }
                advice(open.maxByOrNull { -habits.get().score(theirs, all or it, 8) }!!, Outlook.UNCLEAR)
            }
            else -> {
                val equal = moves.filterIndexed { i, _ -> outcomes[i] == best }
                advice(trickiest(mine, all, equal, budget), if (best == 0) Outlook.DRAW else Outlook.LOSS)
            }
        }
    }

    private fun moves(cells: Long) = CENTER_FIRST.map { cells and columnMask(it) }.filter { it != 0L }

    /**
     * Result of each position for the player who has just played: 1 win, 0 draw, -1 loss, or null
     * when there was not enough time.
     * @param positions pieces of that player, and all the pieces
     */
    private fun outcomes(positions: List<Pair<Long, Long>>, budget: Budget): List<Int?> {
        val found = arrayOfNulls<Int>(positions.size)
        forEach(positions.size) { i ->
            val (just, all) = positions[i]
            val search = proof.Search(budget)
            try {
                found[i] = if (hasFour(just)) 1 else -search.outcome(just xor all, all)
            } catch (e: OutOfTime) {
                // stays unknown
            }
            nodes.addAndGet(search.nodes)
        }
        return found.toList()
    }

    private fun forEach(count: Int, action: (Int) -> Unit) {
        if (isAlone) repeat(count, action) else IntStream.range(0, count).parallel().forEach(action)
    }

    /** Among moves that all win: the one that wins first, and in how many moves if that was seen. */
    private fun quickest(theirs: Long, all: Long, winners: List<Long>, budget: Budget): Pair<Long, Int> {
        val stones = java.lang.Long.bitCount(all)
        lookAhead.budget = budget.part(choiceMs / 3)
        var ranking = winners
        try {
            for (depth in 2..CELLS - stones step 2) {
                val scores = ranking.associateWith { -lookAhead.score(theirs, all or it, depth) }
                ranking = ranking.sortedByDescending { scores.getValue(it) }
                val score = scores.getValue(ranking[0])
                if (score >= FourLookAhead.SEEN) return ranking[0] to (FourLookAhead.WIN - score - stones + 1) / 2
            }
        } catch (e: OutOfTime) {
            // the best so far will do
        }
        return ranking[0] to 0
    }

    // --- When there is nothing to win without help from the other player ---

    /**
     * Among moves with the same result, the one that brings the most against a person: they do not
     * see everything, and play what looks good.
     */
    private fun trickiest(mine: Long, all: Long, moves: List<Long>, budget: Budget): Long {
        if (moves.size == 1) return moves[0]
        val choice = budget.part(choiceMs)
        var best = moves[0]
        for (depth in 0..MAX_TRICKS) {
            val chances = arrayOfNulls<Float>(moves.size)
            forEach(moves.size) { i ->
                try {
                    chances[i] = Tricks(choice).after(mine or moves[i], all or moves[i], depth)
                } catch (e: OutOfTime) {
                    // stays unknown
                }
            }
            if (chances.any { it == null }) break
            best = moves[chances.indices.maxByOrNull { chances[it]!! }!!]
        }
        return best
    }

    /** What to expect from a person: 1 when they will surely let us win, 0 when they will surely win. */
    private inner class Tricks(budget: Budget) {
        private val search = proof.Search(budget)
        private val look = habits.get()

        /** After our move; they are to play. */
        fun after(ours: Long, all: Long, depth: Int): Float {
            val theirs = ours xor all
            val replies = moves(possible(all))
            if (replies.isEmpty()) return DRAW_VALUE
            if (winningCells(theirs, all) and possible(all) != 0L) return 0f
            val likely = likely(theirs, all, replies)
            var sum = 0f
            for ((i, reply) in replies.withIndex()) {
                if (likely[i] < 0.01f) continue
                val next = all or reply
                val outcome = search.outcome(ours, next)
                sum += likely[i] * when {
                    outcome > 0 -> 1f
                    outcome == 0 -> DRAW_VALUE
                    depth > 0 -> LATER * before(ours, next, depth - 1)
                    else -> LATER * later(ours, next)
                }
            }
            return sum
        }

        /** Before our move, in a lost position. */
        private fun before(ours: Long, all: Long, depth: Int): Float {
            var best = 0f
            val possible = possible(all)
            val threats = winningCells(ours xor all, all) and possible
            for (move in moves(if (threats != 0L) threats else possible)) {
                best = maxOf(best, after(ours or move, all or move, depth))
            }
            return best
        }

        /** The same without looking further: the longer it lasts, the more mistakes they can make. */
        private fun later(ours: Long, all: Long): Float {
            val stones = java.lang.Long.bitCount(all)
            val score = look.score(ours, all, 6)
            val moves = if (score <= -FourLookAhead.SEEN) (score + FourLookAhead.WIN - stones) / 2 else 4 + (CELLS - stones) / 6
            return 1 - exp(-0.05f * moves)
        }

        /** How likely a person is to play each move. */
        private fun likely(theirs: Long, all: Long, replies: List<Long>): FloatArray {
            val ours = theirs xor all
            val scores = IntArray(replies.size) { -look.score(ours, all or replies[it], HABIT_DEPTH) }
            val top = scores.max()
            val seen = FloatArray(replies.size) { exp((scores[it] - top) / HABIT_SPREAD) }
            // Now and then they do not look that far.
            val quick = FloatArray(replies.size) {
                val next = all or replies[it]
                if (winningCells(ours, next) and possible(next) != 0L) 0.02f
                else 4f - kotlin.math.abs(3 - java.lang.Long.numberOfTrailingZeros(replies[it]) / 7)
            }
            val seenSum = seen.sum()
            val quickSum = quick.sum()
            return FloatArray(replies.size) { 0.8f * seen[it] / seenSum + 0.2f * quick[it] / quickSum }
        }
    }

    companion object {
        const val COLUMNS = 7
        const val ROWS = 6
        internal const val CELLS = COLUMNS * ROWS
        private const val BOTTOM = 0x0000040810204081L // row 0 of the seven columns
        private const val BOARD = BOTTOM * 0x3f
        /** Rows 1, 3 and 5, counting from 1. */
        internal const val ODD_ROWS = BOTTOM * 0b010101
        internal val CENTER_FIRST = intArrayOf(3, 2, 4, 1, 5, 0, 6)

        private const val MAX_TRICKS = 3
        private const val DRAW_VALUE = 0.5f
        private const val LATER = 0.97f
        private const val HABIT_DEPTH = 4
        private const val HABIT_SPREAD = 30f

        fun bit(column: Int, row: Int): Long = 1L shl (column * 7 + row)

        internal fun columnMask(column: Int): Long = 0x3fL shl (column * 7)

        /** The cells where a piece can land. */
        fun possible(all: Long): Long = (all + BOTTOM) and BOARD

        fun hasFour(p: Long): Boolean {
            val up = p and (p ushr 1)
            val falling = p and (p ushr 6)
            val flat = p and (p ushr 7)
            val rising = p and (p ushr 8)
            return (up and (up ushr 2)) or (falling and (falling ushr 12)) or (flat and (flat ushr 14)) or
                (rising and (rising ushr 16)) != 0L
        }

        /** Empty cells, reachable or not, that would complete a four for [p]. */
        fun winningCells(p: Long, all: Long): Long {
            var r = (p shl 1) and (p shl 2) and (p shl 3)

            var two = (p shl 7) and (p shl 14)
            r = r or (two and ((p shl 21) or (p ushr 7)))
            two = (p ushr 7) and (p ushr 14)
            r = r or (two and ((p ushr 21) or (p shl 7)))

            two = (p shl 6) and (p shl 12)
            r = r or (two and ((p shl 18) or (p ushr 6)))
            two = (p ushr 6) and (p ushr 12)
            r = r or (two and ((p ushr 18) or (p shl 6)))

            two = (p shl 8) and (p shl 16)
            r = r or (two and ((p shl 24) or (p ushr 8)))
            two = (p ushr 8) and (p ushr 16)
            r = r or (two and ((p ushr 24) or (p shl 8)))

            return r and (BOARD xor all)
        }
    }
}
