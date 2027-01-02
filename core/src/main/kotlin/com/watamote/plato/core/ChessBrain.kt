package com.watamote.plato.core

import kotlin.math.abs

/**
 * @param score for me, in hundredths of a pawn
 * @param mateIn my moves until checkmate, or a negative number when it is the other one who mates; 0 otherwise
 * @param gain what I win by it in the next moves, in pawns: see [Chess.WORTH]
 * @param prize the best piece that I take in these moves, or 0
 * @param isStrong false when the real chess program does not work here
 */
class ChessAdvice(val move: Int, val score: Int, val mateIn: Int, val gain: Int, val prize: Int, val isStrong: Boolean, val depth: Int)

/**
 * Chooses the moves. While the other one plays, it prepares the answers to the moves that they will most likely make.
 * @param engine the real chess program, if there is one
 * @param later runs something on another thread
 */
class ChessBrain(private val engine: ChessEngine?, private val later: (() -> Unit) -> Unit) {
    private class Found(val line: ChessLine, val millis: Long)

    private val spare by lazy { ChessSearch() }
    private var last: Pair<String, ChessAdvice>? = null
    /** What to get ready for while the other one plays. */
    private var expected: String? = null
    private val ready = Ahead<String, Found>(later)

    /** Starts the program: it takes a moment. */
    fun warmUp() = later { engine?.start() }

    /** The same answer for the same board. Null when the game is over. @param millis how long to think at most */
    fun advise(board: ChessBoard, millis: Long): ChessAdvice? {
        val name = board.fen()
        last?.let { (of, advice) -> if (of == name) return advice }
        val possible = board.legalMoves()
        if (possible.isEmpty()) return null
        val known = ready[name]?.takeIf { it.line.moves[0] in possible }
        if (known != null && (known.millis >= minOf(GOOD_MS, millis) || possible.size == 1 || known.line.mateIn > 0)) return advice(board, known.line, true)
        expected = null
        ready.stop()
        engine?.wake()
        val found = think(board, if (possible.size == 1) FORCED_MS else millis)?.takeIf { it.moves[0] in possible }
        val line = found ?: spare.think(board.copy(), Budget.ofMillis(maxOf(millis, SPARE_MS)))
            ?: ChessLine(listOf(possible[0]), 0, 0, 0)
        return advice(board, line, found != null)
    }

    /** The program is happy with a draw when it is not ahead. Against somebody weaker, it is better to go on. */
    private fun think(board: ChessBoard, millis: Long, budget: Budget? = null): ChessLine? {
        val line = engine?.think(board, millis, budget) ?: return null
        fun comesBack(move: Int) = board.replayed().also { it.play(move) }.let { it.repetitions() > 0 || it.quiet >= 100 }
        if (line.score !in -EVEN..EVEN || line.mateIn != 0 || !board.isLegal(line.moves[0]) || !comesBack(line.moves[0])) return line
        val others = board.legalMoves().filterNot(::comesBack)
        val other = if (others.isEmpty()) null else engine.think(board, millis / 2, budget, others)
        return other?.takeIf { it.score > -WORTH_IT } ?: line
    }

    private fun advice(board: ChessBoard, line: ChessLine, isStrong: Boolean): ChessAdvice {
        val (gain, prize) = gain(board, line.moves)
        return ChessAdvice(line.moves[0], line.score, line.mateIn, gain, prize, isStrong, line.depth).also { last = board.fen() to it }
    }

    /**
     * Gets ready before the answer is asked for, to give it better and at once.
     * @param isMine whether it is my turn there, and the screen does not say so yet; otherwise the other one plays
     */
    fun expect(board: ChessBoard, isMine: Boolean = false) {
        val name = board.fen()
        if (engine == null || name == expected) return
        expected = name
        val start = board.replayed()
        ready.prepare(AHEAD_MS) { budget ->
            fun find(b: ChessBoard, millis: Long) = work(b.fen(), budget) { _, all -> think(b, millis, all)?.let { Found(it, millis) } }
            if (isMine) for (millis in PASSES) find(start, millis) else {
                val likely = engine.choices(start, FIRST_MS, LIKELY, budget)
                budget.check()
                val moves = start.legalMoves()
                fun after(move: Int) = start.replayed().also { it.play(move) }
                fun isOver(b: ChessBoard) = b.legalMoves().isEmpty()
                val first = likely.filter { it in moves }.map(::after).filterNot(::isOver)
                for (millis in PASSES) for (b in first) find(b, millis)
                // Nobody knows what a weak player does.
                for (move in moves.filter { it !in likely }.sortedByDescending { Chess.WORTH[abs(start.taken(it))] }) {
                    after(move).let { if (!isOver(it)) find(it, REST_MS) }
                }
                // What is found from here helps for all of them.
                engine.prepare(start, LAST_MS)
            }
        }
    }

    fun close() {
        ready.stop()
        engine?.close()
    }

    /** What the pieces taken in these moves are worth, once nothing is taken any more, and the best one that I take. */
    private fun gain(board: ChessBoard, moves: List<Int>): Pair<Int, Int> {
        val b = board.copy()
        val me = b.side
        var balance = 0
        var played = 0
        var prize = 0
        for ((i, move) in moves.withIndex()) {
            if (!b.isLegal(move)) break
            val taken = abs(b.taken(move))
            val worth = Chess.WORTH[taken]
            // Quiet for both, and they had their answer.
            if (i >= 2 && i % 2 == 0 && worth == 0 && Chess.promotion(move) == 0 && !b.isCheck) return balance to prize
            if (i >= FAR) return 0 to 0
            if (b.side == me && taken > prize) prize = taken
            val promoted = if (Chess.promotion(move) != 0) Chess.WORTH[Chess.promotion(move)] - Chess.WORTH[Chess.PAWN] else 0
            balance += (worth + promoted) * if (b.side == me) 1 else -1
            b.play(move)
            played++
        }
        return if (played >= 2 && played % 2 == 0) balance to prize else 0 to 0
    }

    companion object {
        private const val FORCED_MS = 30L
        private const val SPARE_MS = 800L
        /** An answer that took so long to find is as good as any other one. */
        private const val GOOD_MS = 90L
        /** To find the most likely moves, then the answers to those, and at last to all the others. */
        private const val FIRST_MS = 70L
        private const val LIKELY = 4
        private val PASSES = longArrayOf(40, 130)
        private const val REST_MS = 90L
        /** Longer would only warm up the phone. */
        private const val AHEAD_MS = 9_000L
        private const val LAST_MS = 4_000L
        private const val FAR = 9
        /** In hundredths of a pawn: what looks like a draw, and what is not too much to pay for going on. */
        private const val EVEN = 5
        private const val WORTH_IT = 130

        /**
         * How long to think at most: the time is needed to play the move. It stops earlier when it keeps on finding the same.
         * @param left on my clock, in seconds; null when it is not known
         */
        fun millis(left: Int?) = when {
            left == null || left >= 60 -> 180L
            left >= 20 -> 120L
            else -> 70L
        }
    }
}
