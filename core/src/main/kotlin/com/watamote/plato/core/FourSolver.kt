package com.watamote.plato.core

enum class Outlook { WIN, DRAW, LOSS, UNCLEAR }

/** What to play in a "4 in a row" position. Rows count from the bottom, columns from the left. */
class FourAdvice(
    val column: Int,
    val row: Int,
    val outlook: Outlook,
    /** For a [Outlook.WIN]: how many more pieces of mine it takes, this one included; 0 if unknown. */
    val movesToWin: Int,
    /** The opponent would win right away if this cell were left open. */
    val blocks: Boolean,
    /** Columns that let the opponent win on the very next move. */
    val avoid: List<Int>,
    /** Plies looked ahead. */
    val depth: Int,
    val nodes: Long
)

/**
 * Bitboard alpha-beta. A deepening look-ahead finds a good move and any quick win; the rest of the
 * budget then tries to prove win, draw or loss all the way to a full grid.
 *
 * Bit = column * 7 + row; the seventh bit of each column stays empty.
 */
class FourSolver(tableBits: Int = 20) {
    private val shift = 64 - tableBits
    private val keys = LongArray(1 shl tableBits)
    private val entries = IntArray(1 shl tableBits)
    private val orderedMoves = LongArray((CELLS + 1) * COLUMNS)
    private val orderedScores = IntArray((CELLS + 1) * COLUMNS)

    private var nodes = 0L
    private var nodeLimit = Long.MAX_VALUE
    private var deadline = 0L
    private var aborted = false

    /** @return null when the grid is full or already won. */
    fun advise(mine: Long, theirs: Long, budgetMs: Long, maxNodes: Long = Long.MAX_VALUE): FourAdvice? {
        val all = mine or theirs
        val possible = possible(all)
        if (possible == 0L || hasFour(mine) || hasFour(theirs)) return null
        val stones = java.lang.Long.bitCount(all)
        nodes = 0
        aborted = false
        val start = System.nanoTime()
        deadline = start + budgetMs * 1_000_000 * LOOK_AHEAD_SHARE / 100
        nodeLimit = maxNodes / 100 * LOOK_AHEAD_SHARE

        val threats = winningCells(theirs, all)
        val avoid = (0 until COLUMNS).filter { c ->
            val move = possible and columnMask(c)
            move != 0L && winningCells(theirs, all or move) and possible(all or move) != 0L
        }
        fun advice(move: Long, score: Int, depth: Int): FourAdvice {
            val cell = java.lang.Long.numberOfTrailingZeros(move)
            val outlook = when {
                score >= BOOK_WIN -> Outlook.WIN
                score <= -BOOK_WIN -> Outlook.LOSS
                stones + depth >= CELLS -> Outlook.DRAW
                else -> Outlook.UNCLEAR
            }
            val movesToWin = if (score >= PROVEN) (WIN - score - stones + 1) / 2 else 0
            return FourAdvice(
                cell / 7, cell % 7, outlook, movesToWin,
                blocks = move and threats != 0L, avoid = avoid - cell / 7, depth = depth, nodes = nodes
            )
        }

        val winning = winningCells(mine, all) and possible
        if (winning != 0L) return advice(java.lang.Long.lowestOneBit(winning), WIN - stones - 1, 1)

        // Center first; later iterations start from the previous ranking.
        var ranking = CENTER_FIRST.map { possible and columnMask(it) }.filter { it != 0L }
        var best = ranking.first()
        var bestScore = 0
        var reached = 0
        for (depth in 1..CELLS - stones) {
            val scores = LinkedHashMap<Long, Int>()
            var alpha = -INFINITY
            for (move in ranking) {
                val score = -negamax(theirs, all or move, stones + 1, depth - 1, -INFINITY, -alpha)
                if (aborted) break
                scores[move] = score
                if (score > alpha) alpha = score
            }
            if (aborted) {
                // The previous best is searched first, so a better score here is trustworthy.
                scores.maxByOrNull { it.value }?.let { if (it.value > bestScore && scores.size > 1) best = it.key }
                break
            }
            ranking = ranking.sortedByDescending { scores.getValue(it) }
            best = ranking.first()
            bestScore = scores.getValue(best)
            reached = depth
            if (bestScore >= PROVEN || bestScore <= -PROVEN) return advice(best, bestScore, reached)
        }
        if (stones + reached >= CELLS) return advice(best, bestScore, reached)

        aborted = false
        deadline = start + budgetMs * 1_000_000
        nodeLimit = maxNodes
        val full = CELLS - stones
        val goal = Integer.signum(negamax(mine, all, stones, full, -1, 1))
        if (aborted) return advice(best, bestScore, reached)
        if (goal < 0) return advice(best, -BOOK_WIN, full)
        for (move in listOf(best) + (ranking - best)) {
            val score = -negamax(theirs, all or move, stones + 1, full - 1, -goal, 1 - goal)
            if (aborted) break
            if (score >= goal) return advice(move, if (goal > 0) maxOf(score, BOOK_WIN) else 0, full)
        }
        return advice(best, bestScore, reached)
    }

    /** Score for the player owning [me], who is to move. */
    private fun negamax(me: Long, all: Long, stones: Int, depth: Int, alphaIn: Int, betaIn: Int): Int {
        if (++nodes and 1023L == 0L && (nodes > nodeLimit || System.nanoTime() > deadline)) aborted = true
        if (aborted) return 0

        val possible = possible(all)
        if (possible == 0L) return 0
        if (winningCells(me, all) and possible != 0L) return WIN - stones - 1
        val opponent = me xor all
        val threats = winningCells(opponent, all)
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
        // A search meant to reach the full grid can stop where the table has the answer.
        if (stones == FourBook.PIECES && depth == CELLS - stones) return FourBook.outcome(me, all) * BOOK_WIN

        val key = me + all
        val slot = (key * HASH ushr shift).toInt()
        var tableMove = 0L
        if (keys[slot] == key) {
            val e = entries[slot]
            val score = e shr 16
            if ((e shr 8 and 0xff) >= depth || score >= BOOK_WIN || score <= -BOOK_WIN) {
                when (e and 3) {
                    EXACT -> return score
                    LOWER -> if (score > alpha) alpha = score
                    UPPER -> if (score < beta) beta = score
                }
                if (alpha >= beta) return score
            }
            tableMove = moves and columnMask(e shr 2 and 7)
        }

        // Moves that create the most winning cells first, then the center ones.
        val base = stones * COLUMNS
        var count = 0
        for (c in CENTER_FIRST) {
            val move = moves and columnMask(c)
            if (move == 0L) continue
            val value = if (move == tableMove) 100 else java.lang.Long.bitCount(winningCells(me or move, all or move))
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
            if (aborted) return 0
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
        val mine = winningCells(me, all)
        val theirs = winningCells(opponent, all)
        val myRows = if (stones % 2 == 0) ODD_ROWS else ODD_ROWS shl 1
        val theirRows = if (stones % 2 == 0) ODD_ROWS shl 1 else ODD_ROWS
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
        const val COLUMNS = 7
        const val ROWS = 6
        private const val CELLS = COLUMNS * ROWS
        private const val WIN = 10_000
        private const val PROVEN = 9_000 // a win whose distance is known
        private const val BOOK_WIN = 5_000 // a win of unknown distance
        private const val INFINITY = 20_000
        private const val LOOK_AHEAD_SHARE = 35 // percent of the budget
        private const val EXACT = 1
        private const val LOWER = 2
        private const val UPPER = 3
        private const val HASH = -7046029254386353131L
        private const val BOTTOM = 0x0000040810204081L // row 0 of the seven columns
        private const val BOARD = BOTTOM * 0x3f
        private const val ODD_ROWS = BOTTOM * 0b010101
        private val CENTER_FIRST = intArrayOf(3, 2, 4, 1, 5, 0, 6)

        private val PLACEMENT_WEIGHTS: IntArray
        private val PLACEMENT_MASKS: LongArray

        init {
            val byWeight = java.util.TreeMap<Int, Long>()
            for (c in 0 until COLUMNS) for (r in 0 until ROWS) {
                val lines = listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1).sumOf { (dc, dr) ->
                    (0..3).count { k ->
                        (0..3).all { c + (it - k) * dc in 0 until COLUMNS && r + (it - k) * dr in 0 until ROWS }
                    }
                }
                byWeight[lines] = (byWeight[lines] ?: 0L) or bit(c, r)
            }
            PLACEMENT_WEIGHTS = byWeight.keys.toIntArray()
            PLACEMENT_MASKS = byWeight.values.toLongArray()
        }

        fun bit(column: Int, row: Int): Long = 1L shl (column * 7 + row)

        private fun columnMask(column: Int): Long = 0x3fL shl (column * 7)

        /** The cells where a piece can land. */
        fun possible(all: Long): Long = (all + BOTTOM) and BOARD

        fun hasFour(p: Long): Boolean {
            for (step in intArrayOf(1, 6, 7, 8)) {
                val pairs = p and (p ushr step)
                if (pairs and (pairs ushr 2 * step) != 0L) return true
            }
            return false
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
