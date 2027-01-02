package com.watamote.plato.core

/**
 * @param score for me, in hundredths of a pawn
 * @param mateIn my moves until checkmate, or a negative number when it is the other one who mates; 0 otherwise
 * @param gain what I win by it in the next moves, in pawns: see [Chess.WORTH]
 * @param isStrong false when the real chess program does not work here
 */
class ChessAdvice(val move: Int, val score: Int, val mateIn: Int, val gain: Int, val isStrong: Boolean, val depth: Int)

/**
 * Chooses the moves.
 * @param engine the real chess program, if there is one
 * @param later runs something on another thread
 */
class ChessBrain(private val engine: ChessEngine?, private val later: (() -> Unit) -> Unit) {
    private val spare by lazy { ChessSearch() }
    private var last: Pair<String, ChessAdvice>? = null
    /** What to think about while the other one plays. */
    @Volatile private var ahead: String? = null

    /** Starts the program: it takes a moment. */
    fun warmUp() = later { engine?.start() }

    /** The same answer for the same board. Null when the game is over. */
    fun advise(board: ChessBoard, millis: Long): ChessAdvice? {
        ahead = null
        val name = board.fen()
        last?.let { (of, advice) -> if (of == name) return advice }
        val possible = board.legalMoves()
        if (possible.isEmpty()) return null
        val found = engine?.think(board, if (possible.size == 1) FORCED_MS else millis)?.takeIf { it.moves[0] in possible }
        val line = found ?: spare.think(board.copy(), Budget.ofMillis(maxOf(millis, SPARE_MS)))
            ?: ChessLine(listOf(possible[0]), 0, 0, 0)
        return ChessAdvice(line.moves[0], line.score, line.mateIn, gain(board, line.moves), found != null, line.depth)
            .also { last = name to it }
    }

    /**
     * Thinks about this board before the answer is asked for, to give it better and faster: it is the turn of
     * the other one, or the game does not say yet that it is mine.
     */
    fun expect(board: ChessBoard) {
        val name = board.fen()
        if (engine == null || name == ahead) return
        ahead = name
        val mine = board.replayed()
        later { if (ahead == name && mine.legalMoves().isNotEmpty()) engine.prepare(mine, AHEAD_MS) }
    }

    fun close() {
        ahead = null
        engine?.close()
    }

    /** What the pieces taken in these moves are worth, once nothing is taken any more. */
    private fun gain(board: ChessBoard, moves: List<Int>): Int {
        val b = board.copy()
        val me = b.side
        var balance = 0
        var played = 0
        for ((i, move) in moves.withIndex()) {
            if (!b.isLegal(move)) break
            val worth = Chess.WORTH[b.taken(move).let { if (it < 0) -it else it }]
            // Quiet for both, and they had their answer.
            if (i >= 2 && i % 2 == 0 && worth == 0 && Chess.promotion(move) == 0 && !b.isCheck) return balance
            if (i >= FAR) return 0
            val promoted = if (Chess.promotion(move) != 0) Chess.WORTH[Chess.promotion(move)] - Chess.WORTH[Chess.PAWN] else 0
            balance += (worth + promoted) * if (b.side == me) 1 else -1
            b.play(move)
            played++
        }
        return if (played >= 2 && played % 2 == 0) balance else 0
    }

    companion object {
        private const val FORCED_MS = 60L
        private const val SPARE_MS = 800L
        /** Longer would only warm up the phone. */
        private const val AHEAD_MS = 12_000L
        private const val FAR = 9

        /**
         * How long to think at most: the time is needed to play the move. With a whole second, the moves are
         * hardly better than with a quarter of it; with less than that, they start to get worse.
         * @param left on my clock, in seconds; null when it is not known
         */
        fun millis(left: Int?) = when {
            left == null || left >= 90 -> 250L
            left >= 45 -> 180L
            left >= 20 -> 120L
            else -> 70L
        }
    }
}
