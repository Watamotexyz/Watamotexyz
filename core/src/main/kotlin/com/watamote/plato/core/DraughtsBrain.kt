package com.watamote.plato.core

/**
 * @param score for me, in hundredths of a man
 * @param winsIn my moves until the victory, a negative number when it is the other one who wins, 0 when nobody knows
 * @param trap how many pieces I win by letting them take some of mine first, or 0
 * @param gain what I win in the next moves, in pieces
 */
class DraughtsAdvice(val move: DraughtsMove, val score: Int, val winsIn: Int, val trap: Int, val gain: Int, val depth: Int)

/** Chooses the moves. @param later runs something on another thread */
class DraughtsBrain(private val threads: Int, private val later: (() -> Unit) -> Unit) {
    private val searches = HashMap<DraughtsRules, DraughtsSearch>()
    private var last: Pair<DraughtsBoard, DraughtsAdvice>? = null
    /** What may be prepared now, and how long that still takes. */
    @Volatile private var ahead: Any? = null
    @Volatile private var running: Budget? = null
    private var expected: DraughtsBoard? = null

    /**
     * The same answer for the same board. Null when the game is over.
     * @param among the moves that are still possible, when one was started
     */
    fun advise(board: DraughtsBoard, past: List<DraughtsBoard>, among: List<DraughtsMove>, millis: Long): DraughtsAdvice? {
        stop()
        if (among.isEmpty()) last?.let { (of, advice) -> if (of == board) return advice }
        val moves = among.ifEmpty { board.moves() }
        val best = moves.firstOrNull() ?: return null
        val line = synchronized(this) {
            search(board.rules).think(board, Budget.ofMillis(if (moves.size == 1) FORCED_MS else millis), past, among = among)
        } ?: DraughtsLine(listOf(best), 0, 0)
        return explain(board, line).also { if (among.isEmpty()) last = board to it }
    }

    /** Thinks about this board while the other one does: what it finds makes the next answer better. */
    fun expect(board: DraughtsBoard, past: List<DraughtsBoard>) {
        if (board == expected) return
        stop()
        expected = board
        prepare(board, past, AHEAD_MS)
    }

    private fun prepare(board: DraughtsBoard, past: List<DraughtsBoard>, millis: Long) {
        val allowed = Any()
        ahead = allowed
        later {
            synchronized(this) {
                if (ahead !== allowed) return@synchronized
                val search = search(board.rules)
                val budget = Budget.ofMillis(millis)
                running = budget
                // Somebody may have stopped it in the meantime.
                if (ahead === allowed) search.think(board, budget, past)
            }
        }
    }

    /** What never ran before is slow. */
    fun warmUp() = later {
        val isFree = ahead == null
        for (rules in DraughtsRules.values()) synchronized(this) { search(rules) }
        if (isFree && ahead == null) prepare(DraughtsBoard.start(DraughtsRules.ENGLISH, true), emptyList(), WARM_MS)
    }

    fun stop() {
        ahead = null
        running?.stop()
        expected = null
    }

    private fun search(rules: DraughtsRules) = searches.getOrPut(rules) { DraughtsSearch(rules, threads) }

    companion object {
        private const val FORCED_MS = 30L
        /** Longer would only warm up the phone. */
        private const val AHEAD_MS = 8_000L
        private const val WARM_MS = 500L

        /** @param left on my clock, in seconds; null when it is not known */
        fun millis(left: Int?) = when {
            left == null || left >= 60 -> 400L
            left >= 20 -> 250L
            else -> 100L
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
