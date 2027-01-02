package com.watamote.plato.core

/**
 * Follows a game of draughts from what the screen shows. Whoever takes several pieces does it one jump
 * after the other: knowing the moves tells when that is not over.
 */
class DraughtsTracker {
    enum class State {
        /** Something moves, or the header does not tell yet whose turn it is. */
        MOVING,
        THEIRS,
        /** It is my turn on this [board]. */
        MINE
    }

    /** The game so far. */
    var board: DraughtsBoard? = null
        private set
    /** What I can still do, when I am in the middle of a move. */
    var going: List<DraughtsMove> = emptyList()
        private set
    /** How many jumps of it are done. */
    var done = 0
        private set
    /** My color, 1 for the light one, or 0. */
    var mine = 0
        private set
    /** What was on the board since something was taken or a man moved: coming back to that is a draw. */
    val past: List<DraughtsBoard> get() = earlier
    private val earlier = ArrayList<DraughtsBoard>()
    private var last: DraughtsSight? = null
    private var since = 0L

    /**
     * @param isMyTurn what the screen says: it changes a bit before or after the pieces
     * @param time in milliseconds
     */
    fun see(sight: DraughtsSight, isMyTurn: Boolean, time: Long): State {
        if (!sight.isLike(last)) since = time
        last = sight
        val still = time - since
        if (still < STILL_MS || sight.unclear.isNotEmpty()) return State.MOVING
        if (sight.starts != 0) mine = sight.starts
        val known = board
        when {
            sight.starts != 0 -> {
                // The first move can be theirs, or mine.
                if (known == null || known.rules != sight.rules || !isSame(known, sight)) begin(sight.board(mine, isMyTurn))
                else if (known.isMine != isMyTurn) board = known.turned()
            }
            known != null && known.rules == sight.rules && mine != 0 && follow(known, sight) -> Unit
            still < DOUBT_MS -> return State.MOVING
            else -> {
                // Another game, or one that was going on already.
                if (mine == 0 || known == null || known.rules != sight.rules || sight.board(mine, true).let { it.mine == 0L || it.theirs == 0L }) mine = sight.guess()
                begin(sight.board(mine, isMyTurn))
                if (isMyTurn) resume(sight)
            }
        }
        if (!isMyTurn) return State.THEIRS
        if (board!!.isMine) return State.MINE
        // Their piece will move, or mine just did. After so long, the screen must be right.
        if (still < TROUBLE_MS) return State.MOVING
        begin(sight.board(mine, true))
        return State.MINE
    }

    private fun begin(b: DraughtsBoard) {
        board = b
        earlier.clear()
        going = emptyList()
        done = 0
    }

    /** Plays what was played since this board. False when this is another game. */
    private fun follow(from: DraughtsBoard, sight: DraughtsSight): Boolean {
        if (isSame(from, sight)) {
            going = emptyList()
            done = 0
            return true
        }
        val first = from.moves()
        for (m in first) if (isSame(from.after(m), sight)) {
            play(m)
            return true
        }
        if (from.isMine) {
            // One or more jumps of a longer move.
            for (jumps in 1..MOST_JUMPS) {
                val some = first.filter { it.path.size > jumps && isHalfway(from, it, jumps, sight) }
                if (some.isEmpty()) continue
                going = some
                done = jumps
                return true
            }
        }
        for (m in first) {
            val then = from.after(m)
            for (next in then.moves()) if (isSame(then.after(next), sight)) {
                play(m)
                play(next)
                return true
            }
        }
        return false
    }

    private fun play(m: DraughtsMove) {
        val b = board!!
        if (m.taken != 0L || (b.myMen or b.theirMen) and (1L shl m.from) != 0L) earlier.clear() else earlier.add(b)
        board = b.after(m)
        going = emptyList()
        done = 0
    }

    /** Our help started in the middle of a move: the last piece that moved is mine, and goes on. */
    private fun resume(sight: DraughtsSight) {
        val at = sight.marks.singleOrNull { sight.squares[it] * mine > 0 } ?: return
        going = board!!.moves().filter { it.from == at && it.taken != 0L }
    }

    private fun isSame(b: DraughtsBoard, sight: DraughtsSight) = sight.squares.indices.all { b[it] * mine == sight.squares[it] }

    /** What is taken may stay there until the end, or not. */
    private fun isHalfway(b: DraughtsBoard, m: DraughtsMove, jumps: Int, sight: DraughtsSight): Boolean {
        val at = m.path[jumps - 1]
        return sight.squares.indices.all { s ->
            val seen = sight.squares[s] * mine
            when {
                s == at -> seen > 0
                s == m.from -> seen == 0
                m.taken ushr s and 1L != 0L -> seen == 0 || seen == b[s]
                else -> seen == b[s]
            }
        }
    }

    private companion object {
        /** What moves goes from one square to the next faster than that. */
        const val STILL_MS = 80L
        /** Before trusting something strange. */
        const val DOUBT_MS = 450L
        const val TROUBLE_MS = 3000L
        const val MOST_JUMPS = 12
    }
}
