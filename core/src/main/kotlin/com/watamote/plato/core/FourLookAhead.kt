package com.watamote.plato.core

/**
 * Looks a few moves ahead in "4 in a row", the way a person would, and judges what is left with a
 * rule of thumb. Not to be shared between threads.
 *
 * Bits are laid out like in [FourSolver].
 */
internal class FourLookAhead(tableBits: Int) {
    private val shift = 64 - tableBits
    private val keys = LongArray(1 shl tableBits)
    private val entries = IntArray(1 shl tableBits)
    private val orderedMoves = LongArray((CELLS + 1) * COLUMNS)
    private val orderedScores = IntArray((CELLS + 1) * COLUMNS)
    private var nodes = 0L

    /** As in [System.nanoTime]; [FourProof.OutOfTime] is thrown after that. */
    var deadline = Long.MAX_VALUE

    /**
     * Score for the player to move, whose pieces are [me]: [WIN] minus the number of pieces on the
     * grid at the end for a win that was seen.
     * @param depth how many pieces to look ahead
     */
    fun score(me: Long, all: Long, depth: Int, alpha: Int = -INFINITY, beta: Int = INFINITY) =
        negamax(me, all, java.lang.Long.bitCount(all), depth, alpha, beta)

    private fun negamax(me: Long, all: Long, stones: Int, depth: Int, alphaIn: Int, betaIn: Int): Int {
        if (++nodes and 1023L == 0L && System.nanoTime() > deadline) throw FourProof.OutOfTime()

        val possible = FourSolver.possible(all)
        if (possible == 0L) return 0
        if (FourSolver.winningCells(me, all) and possible != 0L) return WIN - stones - 1
        val opponent = me xor all
        val threats = FourSolver.winningCells(opponent, all)
        var moves = possible
        val forced = possible and threats
        if (forced != 0L) {
            if (forced and (forced - 1) != 0L) return stones + 2 - WIN
            moves = forced
        }
        // Playing right under a winning cell of the opponent hands it over.
        moves = moves and (threats ushr 1).inv()
        if (moves == 0L) return stones + 2 - WIN
        if (stones >= CELLS - 2) return 0

        var alpha = alphaIn
        var beta = betaIn
        val ceiling = WIN - stones - 3
        if (beta > ceiling) {
            beta = ceiling
            if (alpha >= beta) return beta
        }
        val floor = stones + 4 - WIN
        if (alpha < floor) {
            alpha = floor
            if (alpha >= beta) return alpha
        }
        if (depth <= 0) return evaluate(me, opponent, all, stones)

        val key = me + all
        val slot = (key * HASH ushr shift).toInt()
        var tableMove = 0L
        if (keys[slot] == key) {
            val e = entries[slot]
            val score = e shr 16
            if ((e shr 8 and 0xff) >= depth || score >= SEEN || score <= -SEEN) {
                when (e and 3) {
                    EXACT -> return score
                    LOWER -> if (score > alpha) alpha = score
                    UPPER -> if (score < beta) beta = score
                }
                if (alpha >= beta) return score
            }
            tableMove = moves and FourSolver.columnMask(e shr 2 and 7)
        }

        // Moves that create the most winning cells first, then the center ones.
        val base = stones * COLUMNS
        var count = 0
        for (c in FourSolver.CENTER_FIRST) {
            val move = moves and FourSolver.columnMask(c)
            if (move == 0L) continue
            val value = if (move == tableMove) 100 else bits(FourSolver.winningCells(me or move, all or move))
            var i = count++
            while (i > 0 && orderedScores[base + i - 1] < value) {
                orderedScores[base + i] = orderedScores[base + i - 1]
                orderedMoves[base + i] = orderedMoves[base + i - 1]
                i--
            }
            orderedScores[base + i] = value
            orderedMoves[base + i] = move
        }

        val alphaStart = alpha
        var best = -INFINITY
        var bestMove = 0L
        for (i in 0 until count) {
            val move = orderedMoves[base + i]
            val next = all or move
            var score: Int
            if (i == 0) {
                score = -negamax(opponent, next, stones + 1, depth - 1, -beta, -alpha)
            } else {
                score = -negamax(opponent, next, stones + 1, depth - 1, -alpha - 1, -alpha)
                if (score > alpha && score < beta) {
                    score = -negamax(opponent, next, stones + 1, depth - 1, -beta, -alpha)
                }
            }
            if (score > best) {
                best = score
                bestMove = move
                if (score > alpha) alpha = score
                if (alpha >= beta) break
            }
        }
        val flag = if (best <= alphaStart) UPPER else if (best >= beta) LOWER else EXACT
        keys[slot] = key
        entries[slot] = (best shl 16) or (depth shl 8) or
            (java.lang.Long.numberOfTrailingZeros(bestMove) / 7 shl 2) or flag
        return best
    }

    /**
     * Cells completing a four decide most games: the first player benefits from the ones on odd
     * rows, the second player from the ones on even rows, because of who is forced to fill below.
     */
    private fun evaluate(me: Long, opponent: Long, all: Long, stones: Int): Int {
        val mine = FourSolver.winningCells(me, all)
        val theirs = FourSolver.winningCells(opponent, all)
        val myRows = if (stones % 2 == 0) FourSolver.ODD_ROWS else FourSolver.ODD_ROWS shl 1
        val theirRows = if (stones % 2 == 0) FourSolver.ODD_ROWS shl 1 else FourSolver.ODD_ROWS
        return 45 * bits(mine and myRows) + 15 * bits(mine and myRows.inv()) -
            45 * bits(theirs and theirRows) - 15 * bits(theirs and theirRows.inv()) +
            placement(me) - placement(opponent)
    }

    /** Number of possible fours through each occupied cell. */
    private fun placement(p: Long): Int {
        var sum = 0
        for (i in PLACEMENT_MASKS.indices) sum += PLACEMENT_WEIGHTS[i] * bits(p and PLACEMENT_MASKS[i])
        return sum
    }

    private fun bits(v: Long) = java.lang.Long.bitCount(v)

    companion object {
        const val WIN = 10_000
        /** From there on, a score is a win that was seen to the end. */
        const val SEEN = 9_000
        private const val INFINITY = 20_000
        private const val COLUMNS = FourSolver.COLUMNS
        private const val CELLS = FourSolver.CELLS
        private const val EXACT = 1
        private const val LOWER = 2
        private const val UPPER = 3
        private const val HASH = -7046029254386353131L

        private val PLACEMENT_WEIGHTS: IntArray
        private val PLACEMENT_MASKS: LongArray

        init {
            val byWeight = java.util.TreeMap<Int, Long>()
            for (c in 0 until COLUMNS) for (r in 0 until FourSolver.ROWS) {
                val lines = listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1).sumOf { (dc, dr) ->
                    (0..3).count { k ->
                        (0..3).all { c + (it - k) * dc in 0 until COLUMNS && r + (it - k) * dr in 0 until FourSolver.ROWS }
                    }
                }
                byWeight[lines] = (byWeight[lines] ?: 0L) or FourSolver.bit(c, r)
            }
            PLACEMENT_WEIGHTS = byWeight.keys.toIntArray()
            PLACEMENT_MASKS = byWeight.values.toLongArray()
        }
    }
}
