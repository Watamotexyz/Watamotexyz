package com.watamote.plato.core

import kotlin.math.abs

/**
 * Follows a game from what the screen shows. Knowing the moves tells more than the pieces do: who can
 * still castle, which pawn can be taken in passing, and what would be a draw.
 */
class ChessTracker {
    enum class State {
        /** Something moves, or the header does not tell yet whose turn it is. */
        MOVING,
        THEIRS,
        /** It is my turn on this [board]. */
        MINE,
        /** The pieces cannot be read. */
        LOST
    }

    /** The game so far. */
    var board: ChessBoard? = null
        private set
    private var last: ChessSight? = null
    private var since = 0L

    /**
     * @param isMyTurn what the header says: it changes a bit before or after the pieces
     * @param time in milliseconds
     */
    fun see(sight: ChessSight, isMyTurn: Boolean, time: Long): State {
        if (!sight.isLike(last)) since = time
        last = sight
        val still = time - since
        if (still < STILL_MS) return State.MOVING
        val me = sight.mySide
        val known = board
        val missing = known?.let { explain(it, sight) }
        when {
            missing != null -> {
                if (missing.doubts > 0 && still < DOUBT_MS) return State.MOVING
                missing.moves.forEach(known::play)
            }
            sight.isStart -> board = ChessBoard.start()
            still < DOUBT_MS -> return State.MOVING
            !sight.isSure -> return if (still > TROUBLE_MS) State.LOST else State.MOVING
            else -> {
                // Another game, or one that was going on already.
                val mover = sight.lastMove?.let { (_, to) -> if (sight.squares[to] > 0) Chess.WHITE else Chess.BLACK }
                val side = if (mover != null) -mover else if (isMyTurn) me else -me
                board = begin(sight, side) ?: begin(sight, -side) ?: return if (still > TROUBLE_MS) State.LOST else State.MOVING
            }
        }
        if (!isMyTurn) return State.THEIRS
        if (board!!.side == me) return State.MINE
        // Their piece will move, or mine just did. After so long, the header must be right.
        if (still < TROUBLE_MS || sight.isStart || !sight.isSure) return State.MOVING
        board = begin(sight, me) ?: return State.MOVING
        return State.MINE
    }

    /** A game that was already going on: whoever has their king and rook at their place may castle. */
    private fun begin(sight: ChessSight, side: Int): ChessBoard? {
        val passing = sight.lastMove?.let { (from, to) ->
            val isPawn = sight.squares[to] == -side * Chess.PAWN
            if (isPawn && abs(from - to) == 16) (from + to) / 2 else null
        }
        return ChessBoard.of(sight.squares, side, enPassant = passing ?: -1)
    }

    /** @param doubts how many squares do not look exactly as they should */
    private class Path(val moves: List<Int>, val doubts: Int)

    /** The moves that were played since this board, or null when this is another game. */
    private fun explain(from: ChessBoard, sight: ChessSight): Path? {
        var best: Path? = null
        for (count in 0..MOST_MOVES) {
            val found = search(from, sight, count) ?: continue
            if (found.doubts == 0) return found
            if (best == null || found.doubts < best.doubts) best = found
        }
        return best
    }

    private fun search(on: ChessBoard, sight: ChessSight, left: Int): Path? {
        var wrong = 0
        var doubts = 0
        for (i in 0 until 64) {
            val here = on[i]
            val seen = sight.squares[i]
            if (here == seen) continue
            if (i in sight.unclear || here * seen > 0) doubts++ else wrong++
        }
        if (left == 0) return if (wrong == 0 && doubts <= MOST_DOUBTS) Path(emptyList(), doubts) else null
        // One move changes two squares, four for castling.
        if (wrong > 4 * left) return null
        var best: Path? = null
        for (move in on.legalMoves()) {
            on.play(move)
            val rest = search(on, sight, left - 1)
            on.undo()
            if (rest != null && (best == null || rest.doubts < best.doubts)) best = Path(listOf(move) + rest.moves, rest.doubts)
        }
        return best
    }

    private companion object {
        /** What moves goes from one square to the next faster than that. */
        const val STILL_MS = 110L
        /** Before trusting something strange. */
        const val DOUBT_MS = 450L
        const val TROUBLE_MS = 3000L
        /** The game can go that far while we are not looking. */
        const val MOST_MOVES = 3
        const val MOST_DOUBTS = 3
    }
}
