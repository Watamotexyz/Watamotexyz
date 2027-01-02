package com.watamote.plato.core

import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.floor

/**
 * Follows a game from what the screen shows, also under our own drawing and while pieces are on their way.
 * Knowing the moves tells more than the pieces do: who can still castle, which pawn can be taken in
 * passing, what would be a draw, and that a move is over before the eye can be sure of it.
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
    /** Grows with each move that is seen, and when another game begins. */
    var version = 0
        private set
    /** The boards that this one came from, the last one at the end: some move may not be what it looked like. */
    private val trail = ArrayList<ChessBoard>()
    private var last: ChessSight? = null
    private var since = 0L
    /** This game colors the squares of the last move: then a move without that is not over. */
    private var hasMarks = false
    /** Where the last move that was understood came from and went to. */
    private var knownMarks = emptySet<Int>()
    /** Whether other squares are colored than when that move was understood. */
    private var areNewMarks = false
    /** A move that the colors told before the piece has arrived, and since when. */
    private var arriving: Int? = null
    private var arrivingSince = 0L
    private var inHandSince = 0L
    /** The moves led to this board from one that was sure: then it also tells whose turn it is. */
    private var isFollowed = false
    /** What [explain] found for the picture that is there now. */
    private val explained = IdentityHashMap<ChessBoard, Path?>()

    /**
     * @param isMyTurn what the header says: it changes a bit before or after the pieces
     * @param time in milliseconds
     */
    fun see(sight: ChessSight, isMyTurn: Boolean, time: Long): State {
        if (!sight.isLike(last)) since = time
        if (since == time || last!!.covered != sight.covered || last!!.marks != sight.marks) explained.clear()
        if (sight.marks.size == 2) hasMarks = true
        if (last != null && last!!.marks.toSet() != sight.marks.toSet()) areNewMarks = true
        last = sight
        val still = time - since
        val state = catchUp(sight, isMyTurn, still, time)
        if (state != null) return state
        val now = board!!
        if (now.side == sight.mySide) return if (isMyTurn || isFollowed) State.MINE else State.THEIRS
        if (!isMyTurn) return State.THEIRS
        // Their piece will move, or mine just did. After so long, the header must be right.
        if (still < TROUBLE_MS || sight.isStart || !sight.isSure) return State.MOVING
        begin(sight, sight.mySide) ?: return State.MOVING
        return State.MINE
    }

    /** Plays what was played since the last time. Null when [board] is right again. */
    private fun catchUp(sight: ChessSight, isMyTurn: Boolean, still: Long, time: Long): State? {
        val known = board
        val marks = sight.marks.toSet()
        if (known != null) {
            val path = explain(known, sight, marks)
            if (path != null && path.odd == 0) return follow(path, marks, still)
            // The one that is on its way may take its time.
            val coming = arriving
            if (coming != null && time - arrivingSince < ARRIVAL_MS && isComing(coming, sight, still)) return null
            announced(known, sight, marks)?.let { moves ->
                play(moves)
                arriving = moves.last()
                arrivingSince = time
                return null
            }
            if (path != null) return follow(path, marks, still)
            val inHand = inHand(known, sight)
            if (inHand < 0) inHandSince = 0 else {
                if (inHandSince == 0L) inHandSince = time
                // What stays where it does not belong was put there.
                val isPutDown = inHand > 0 && sight.isSure && still >= PUT_DOWN_MS
                if (time - inHandSince < IN_HAND_MS && !isPutDown) return State.MOVING
            }
            // Some move was not what it looked like, such as a piece that was only held over a square.
            for (i in trail.indices.reversed()) {
                val other = explain(trail[i], sight, marks)?.takeIf { it.odd == 0 } ?: continue
                val isLast = i == trail.size - 1
                if (still < if (!isLast) DOUBT_MS else if (other.moves.isEmpty()) STILL_MS else maxOf(STILL_MS, patience(other, marks, true))) return State.MOVING
                backTo(i)
                play(other.moves)
                return null
            }
            if (trail.isNotEmpty() && isTakenBack(trail.last(), known, sight)) {
                if (still >= STILL_MS) backTo(trail.size - 1)
                return State.MOVING
            }
        }
        if (sight.isStart) {
            if (still < STILL_MS) return State.MOVING
            begin(ChessBoard.start(), marks)
            return null
        }
        if (still < if (known == null) NEW_MS else DOUBT_MS) return State.MOVING
        if (!sight.isSure) return if (still > TROUBLE_MS) State.LOST else State.MOVING
        // Another game, or one that was going on already.
        val mover = sight.lastMove?.let { (_, to) -> if (sight.squares[to] > 0) Chess.WHITE else Chess.BLACK }
        val side = if (mover != null) -mover else if (isMyTurn) sight.mySide else -sight.mySide
        return if (begin(sight, side) ?: begin(sight, -side) != null) null else if (still > TROUBLE_MS) State.LOST else State.MOVING
    }

    private fun follow(path: Path, marks: Set<Int>, still: Long): State? {
        inHandSince = 0
        if (path.moves.isNotEmpty()) {
            if (still < patience(path, marks)) return State.MOVING
            arriving = null
            play(path.moves)
        } else arriving = null
        return null
    }

    /**
     * How long a picture that tells of these moves has to stay the same.
     * @param areNew whether the colors of the squares have changed since the board that they start from
     */
    private fun patience(path: Path, marks: Set<Int>, areNew: Boolean = areNewMarks): Long {
        val move = path.moves.lastOrNull() ?: return 0
        val isMarked = areNew && marks.size == 2 && Chess.from(move) in marks && Chess.to(move) in marks
        return when {
            path.odd > 0 || path.isTied -> DOUBT_MS
            isMarked -> 0
            hasMarks -> UNMARKED_MS
            path.doubts > 0 -> DOUBT_MS
            else -> STILL_MS
        }
    }

    private fun play(moves: List<Int>) {
        inHandSince = 0
        if (moves.isEmpty()) return
        val now = board!!
        for (move in moves) {
            if (trail.size == LONGEST_TRAIL) trail.removeAt(0)
            trail.add(now.replayed())
            now.play(move)
        }
        explained.clear()
        isFollowed = true
        version++
        knownMarks = moves.last().let { setOf(Chess.from(it), Chess.to(it)) }
        areNewMarks = false
    }

    /** The moves since then were not what they looked like. */
    private fun backTo(index: Int) {
        board = trail[index]
        while (trail.size > index) trail.removeAt(trail.size - 1)
        explained.clear()
        arriving = null
        version++
    }

    private fun begin(b: ChessBoard, marks: Set<Int>) {
        board = b
        version++
        trail.clear()
        explained.clear()
        isFollowed = false
        arriving = null
        inHandSince = 0
        knownMarks = marks
        areNewMarks = false
        hasMarks = marks.size == 2
    }

    /** A game that was already going on: whoever has their king and rook at their place may castle. */
    private fun begin(sight: ChessSight, side: Int): ChessBoard? {
        val passing = sight.lastMove?.let { (from, to) ->
            val isPawn = sight.squares[to] == -side * Chess.PAWN
            if (isPawn && abs(from - to) == 16) (from + to) / 2 else null
        }
        // When we only lost track of it for a while, what was lost before still is.
        val rights = board?.takeIf { old -> (0 until 64).count { old[it] == sight.squares[it] } >= SAME_GAME }?.castling ?: 15
        return ChessBoard.of(sight.squares, side, rights, enPassant = passing ?: -1)?.also { begin(it, sight.marks.toSet()) }
    }

    // --- Comparing what is seen with what is known ---

    /**
     * @param doubts how many squares do not look exactly as they should, and [odd] those where even the color does not fit
     * @param blind how many can only be guessed, under our own drawing
     * @param key of the board at the end
     */
    private class Path(val moves: List<Int>, val doubts: Int, val odd: Int, val blind: Int, val isMarked: Boolean, val key: Long) {
        val isExact get() = doubts == 0 && odd == 0 && blind == 0
        val cost get() = 1000 * odd + 100 * doubts + 10 * blind + if (isMarked) 0 else 1
        /** Other moves that lead to another board are as likely. */
        var isTied = false
    }

    // What [compare] finds.
    private var wrong = 0
    private var doubts = 0
    private var odd = 0
    private var blind = 0
    /** One bit for each square that is not as it should be. */
    private var others = 0L

    private fun compare(on: ChessBoard, sight: ChessSight) {
        wrong = 0
        doubts = 0
        odd = 0
        blind = 0
        others = 0
        for (i in 0 until 64) {
            val here = on[i]
            val seen = sight.squares[i]
            if (here == seen) continue
            others = others or (1L shl i)
            when {
                // Our arrow can hide a pawn, or make two kinds look the same.
                i in sight.covered && (seen == 0 || here * seen > 0 || i in sight.unclear) -> blind++
                here * seen > 0 -> doubts++
                i in sight.unclear -> odd++
                else -> wrong++
            }
        }
    }

    /** The moves that were played since this board, or null when it does not lead there. */
    private fun explain(from: ChessBoard, sight: ChessSight, marks: Set<Int>): Path? = if (from in explained) explained[from] else {
        var best: Path? = null
        for (count in 0..MOST_MOVES) {
            val found = search(from, sight, marks, count, 0) ?: continue
            if (best == null || found.cost < best.cost) best = found
            if (found.isExact) break
        }
        best.also { explained[from] = it }
    }

    /** @param last the move that led here */
    private fun search(on: ChessBoard, sight: ChessSight, marks: Set<Int>, left: Int, last: Int): Path? {
        compare(on, sight)
        if (left == 0) {
            val isMarked = last == 0 || Chess.from(last) in marks && Chess.to(last) in marks
            return if (wrong == 0 && doubts + odd <= MOST_DOUBTS) Path(emptyList(), doubts, odd, blind, isMarked, on.key) else null
        }
        // One move changes two squares, four for castling.
        if (wrong > 4 * left) return null
        var best: Path? = null
        // Whatever moved is not where it was any more.
        for (move in on.legalMoves(others)) {
            on.play(move)
            val rest = search(on, sight, marks, left - 1, move)
            on.undo()
            if (rest == null) continue
            if (best == null || rest.cost < best.cost) {
                best = Path(listOf(move) + rest.moves, rest.doubts, rest.odd, rest.blind, rest.isMarked, rest.key).also { it.isTied = rest.isTied }
            } else if (rest.cost == best.cost && rest.key != best.key && !rest.isExact) best.isTied = true
        }
        return best
    }

    /**
     * The colors of the squares change as soon as a move is played, and the piece arrives later: that tells
     * what it is before it is over. Before that, the other one may have played too.
     */
    private fun announced(known: ChessBoard, sight: ChessSight, marks: Set<Int>): List<Int>? {
        if (marks.size != 2 || marks == knownMarks || !areNewMarks) return null
        val both = marks.fold(0L) { all, s -> all or (1L shl s) }
        var best: List<Int>? = null
        var least = MOST_STRANGE + 1
        var isOnly = true
        fun look(on: ChessBoard, first: Int?) {
            for (move in on.legalMoves(both)) {
                if (Chess.from(move) !in marks || Chess.to(move) !in marks) continue
                val strange = strange(on, move, sight)
                if (strange > MOST_STRANGE || strange > least) continue
                isOnly = strange < least
                least = strange
                best = listOfNotNull(first, move)
            }
        }
        look(known, null)
        if (least > 0) {
            compare(known, sight)
            for (first in known.legalMoves(others)) {
                known.play(first)
                look(known, first)
                known.undo()
            }
        }
        return best?.takeIf { isOnly }
    }

    /** How many squares are not as before this move, although it does not touch them. The piece has left, or there are too many. */
    private fun strange(on: ChessBoard, move: Int, sight: ChessSight): Int {
        val from = Chess.from(move)
        if (sight.squares[from] != 0 && from !in sight.unclear) return Int.MAX_VALUE
        val way = way(from, Chess.to(move))
        return (0 until 64).count { on[it] != sight.squares[it] && way ushr it and 1L == 0L && it !in sight.covered }
    }

    /** One bit for each square that a piece passes over. */
    private fun way(from: Int, to: Int): Long {
        var all = (1L shl from) or (1L shl to)
        for (i in 0..WAY_STEPS) {
            val file = Chess.file(from) + (Chess.file(to) - Chess.file(from)) * i / WAY_STEPS.toFloat()
            val rank = Chess.rank(from) + (Chess.rank(to) - Chess.rank(from)) * i / WAY_STEPS.toFloat()
            for (x in floor(file + NARROW).toInt()..floor(file + 1 - NARROW).toInt()) for (y in floor(rank + NARROW).toInt()..floor(rank + 1 - NARROW).toInt()) {
                if (x in 0..7 && y in 0..7) all = all or (1L shl Chess.square(x, y))
            }
        }
        return all
    }

    /** The piece that was told of has not arrived yet. When it stays somewhere else, it was another move. */
    private fun isComing(move: Int, sight: ChessSight, still: Long): Boolean {
        val strange = strange(trail.last(), move, sight)
        return strange == 0 || strange <= MOST_STRANGE && (still < STUCK_MS || !sight.isSure)
    }

    /**
     * I hold one of my pieces: it is not on its square, and everything else is there.
     * @return how many squares look strange, or -1 when that is not what happens
     */
    private fun inHand(known: ChessBoard, sight: ChessSight): Int {
        if (known.side != sight.mySide) return -1
        var missing = 0
        var strange = 0
        for (i in 0 until 64) {
            val here = known[i]
            val seen = sight.squares[i]
            if (here == seen || i in sight.covered) continue
            if (here * known.side > 0 && (seen == 0 || i in sight.unclear)) missing++ else strange++
        }
        return if (missing in 1..2 && strange <= MOST_STRANGE) strange else -1
    }

    /** The piece that I had put down is in my hand again: neither where it was nor where it went. */
    private fun isTakenBack(before: ChessBoard, known: ChessBoard, sight: ChessSight): Boolean {
        if (before.side != sight.mySide) return false
        compare(known, sight)
        val to = (0 until 64).singleOrNull { others ushr it and 1L != 0L && known[it] * before.side > 0 && sight.squares[it] == 0 && it !in sight.unclear }
        return to != null && before[to] != known[to] && inHand(before, sight) >= 0
    }

    private companion object {
        /** What moves goes from one square to the next faster than that. */
        const val STILL_MS = 80L
        /** For a move that the game did not color, when it colors the others. */
        const val UNMARKED_MS = 250L
        /** For a game that was going on before we looked. */
        const val NEW_MS = 250L
        /** Before trusting something strange. */
        const val DOUBT_MS = 450L
        const val TROUBLE_MS = 3000L
        /** The longest way that a piece takes; it never stops for so long. */
        const val ARRIVAL_MS = 1500L
        const val STUCK_MS = 200L
        /** How long somebody holds a piece, and how long without moving. */
        const val IN_HAND_MS = 10_000L
        const val PUT_DOWN_MS = 800L
        /** The game can go that far while we are not looking. */
        const val MOST_MOVES = 3
        const val MOST_DOUBTS = 3
        /** A piece on its way is over four squares at most. */
        const val MOST_STRANGE = 4
        const val LONGEST_TRAIL = 4
        /** For [way]: every place on it, and how far the piece is from the edges of a square in its middle. */
        const val WAY_STEPS = 16
        const val NARROW = 0.1f
        const val SAME_GAME = 48
    }
}
