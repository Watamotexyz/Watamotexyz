package com.watamote.plato.core

/**
 * @param score for me, in hundredths of a man
 * @param winsIn my moves until the victory, a negative number when it is the other one who wins, 0 when nobody knows
 * @param trap how many pieces I win by letting them take some of mine first, or 0
 * @param gain what I win in the next moves, in pieces
 */
class DraughtsAdvice(val move: DraughtsMove, val score: Int, val winsIn: Int, val trap: Int, val gain: Int, val depth: Int)

/**
 * Chooses the moves. While the other one plays, it prepares the answer to each move that they can make.
 * @param later runs something on another thread
 */
class DraughtsBrain(private val threads: Int, private val later: (() -> Unit) -> Unit) {
    private class Found(val line: DraughtsLine, val millis: Long)

    private val searches = HashMap<DraughtsRules, DraughtsSearch>()
    private var last: Pair<DraughtsBoard, DraughtsAdvice>? = null
    private val ready = Ahead<DraughtsBoard, Found>(later)
    private var expected: DraughtsBoard? = null

    /**
     * The same answer for the same board. Null when the game is over.
     * @param among the moves that are still possible, when one was started
     * @param millis how long to think at most
     */
    fun advise(board: DraughtsBoard, past: List<DraughtsBoard>, among: List<DraughtsMove>, millis: Long): DraughtsAdvice? {
        if (among.isEmpty()) last?.let { (of, advice) -> if (of == board) return advice }
        val moves = among.ifEmpty { board.moves() }
        val best = moves.firstOrNull() ?: return null
        val known = if (among.isEmpty()) ready[board] else null
        if (known != null && (known.millis >= minOf(GOOD_MS, millis) || moves.size == 1)) return explain(board, known.line).also { last = board to it }
        stop()
        val line = synchronized(this) {
            search(board.rules).think(board, Budget.ofMillis(if (moves.size == 1) FORCED_MS else millis), past, among = among, isQuick = true)
        } ?: DraughtsLine(listOf(best), 0, 0)
        return explain(board, line).also { if (among.isEmpty()) last = board to it }
    }

    /**
     * Gets ready for what comes next: it is the turn of the other one, or the screen does not say yet that it is mine.
     * @param past see [DraughtsSearch.think]
     */
    fun expect(board: DraughtsBoard, past: List<DraughtsBoard>) {
        if (board == expected) return
        expected = board
        ready.prepare(AHEAD_MS) { budget ->
            fun find(b: DraughtsBoard, millis: Long, earlier: List<DraughtsBoard>) = work(b, budget) { _, all ->
                synchronized(this@DraughtsBrain) { search(b.rules).think(b, all.part(millis), earlier) }?.let { Found(it, millis) }
            }
            if (board.isMine) for (millis in PASSES) find(board, millis, past) else {
                // Their best move is the most likely one.
                val likely = synchronized(this@DraughtsBrain) { search(board.rules).think(board, budget.part(PASSES[0]), past) }?.moves?.first()
                val next = board.moves().sortedByDescending { if (it == likely) 2 else if (it.taken != 0L) 1 else 0 }
                    .map { board.after(it) to if (it.taken != 0L || (board.theirMen ushr it.from) and 1L != 0L) emptyList() else past + board }
                for (millis in PASSES) for ((b, earlier) in next) if (b.moves().size > 1 || millis == PASSES[0]) find(b, millis, earlier)
            }
        }
    }

    /** What never ran before is slow. */
    fun warmUp() = later {
        for (rules in DraughtsRules.values()) synchronized(this) { search(rules) }
        if (expected == null) synchronized(this) {
            search(DraughtsRules.ENGLISH).think(DraughtsBoard.start(DraughtsRules.ENGLISH, true), Budget.ofMillis(WARM_MS))
        }
    }

    fun stop() {
        ready.stop()
        expected = null
    }

    private fun search(rules: DraughtsRules) = searches.getOrPut(rules) { DraughtsSearch(rules, threads) }

    companion object {
        private const val FORCED_MS = 20L
        /** An answer that took so long to find is as good as any other one. */
        private const val GOOD_MS = 100L
        private val PASSES = longArrayOf(30, 120, 350)
        /** Longer would only warm up the phone. */
        private const val AHEAD_MS = 8_000L
        private const val WARM_MS = 500L

        /** How long to think at most. @param left on my clock, in seconds; null when it is not known */
        fun millis(left: Int?) = when {
            left == null || left >= 60 -> 220L
            left >= 20 -> 150L
            else -> 80L
        }

        fun explain(board: DraughtsBoard, line: DraughtsLine): DraughtsAdvice {
            val winsIn = when {
                line.isWon -> (DraughtsSearch.WIN - line.score + 1) / 2
                line.isLost -> -((DraughtsSearch.WIN + line.score + 1) / 2)
                else -> 0
            }
            // Who takes what from now on, until it is quiet.
            var b = board
            var balance = 0
            var lost = 0
            var trap = 0
            var gain = 0
            for ((i, m) in line.moves.withIndex()) {
                if (i > 0 && m.taken == 0L) break
                if (i % 2 == 0) balance += m.count else {
                    balance -= m.count
                    lost += m.count
                }
                b = b.after(m)
                // Only what is left once the other one has answered counts.
                gain = if (b.moves().any { it.taken != 0L }) gain else balance
            }
            if (line.moves[0].taken == 0L && lost > 0 && gain > 0) trap = gain + lost
            return DraughtsAdvice(line.moves[0], line.score, winsIn, trap, gain, line.depth)
        }
    }
}
