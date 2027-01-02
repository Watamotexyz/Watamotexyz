package com.watamote.plato.core

import java.util.IdentityHashMap

/**
 * Follows a game of draughts from what the screen shows, also under our own drawing and while pieces are on
 * their way. Only legal moves are believed: that is how a man becomes a king, and nothing else is one.
 * Whoever takes several pieces does it one jump after the other: knowing the moves tells when that is not over.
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
    /** Grows with each move and each jump that is seen, and when another game begins. */
    var version = 0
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
    val past: List<DraughtsBoard> get() = quiet
    private val quiet = ArrayList<DraughtsBoard>()

    /** The boards that this one came from, the last one at the end: some move may not be what it looked like. */
    private val trail = ArrayList<DraughtsBoard>()
    /** The moves led to this board from one that was sure: then it also tells whose turn it is. */
    private var isFollowed = false
    private var last: DraughtsSight? = null
    private var since = 0L
    /** This game shows where the last piece went: then a move without that is not over. */
    private var hasMarks = false
    /** Where the last move that was understood came from and went to. */
    private var knownMarks = emptySet<Int>()
    /** Whether other squares have a yellow edge than when that move was understood. */
    private var areNewMarks = false
    /** A move that the edges of the squares told before the piece has arrived, and since when. */
    private var arriving: DraughtsMove? = null
    private var arrivingSince = 0L
    private var inHandSince = 0L
    /** Since when some piece is not of the kind that it should be. */
    private var oddSince = 0L
    /** What [explain] found for the picture that is there now. */
    private val explained = IdentityHashMap<DraughtsBoard, List<DraughtsMove>?>()

    /**
     * @param isMyTurn what the screen says: it changes a bit before or after the pieces
     * @param time in milliseconds
     */
    fun see(sight: DraughtsSight, isMyTurn: Boolean, time: Long): State {
        if (!sight.isLike(last)) since = time
        if (sight.marks.size == 2) hasMarks = true
        if (since == time || last!!.marks != sight.marks || last!!.framed != sight.framed || last!!.unclear != sight.unclear) explained.clear()
        last?.let { old ->
            val out = old.framed + sight.framed
            if (old.marks.toSet() - out != sight.marks.toSet() - out) areNewMarks = true
        }
        last = sight
        val still = time - since
        val state = catchUp(sight, isMyTurn, still, time)
        if (state != null) return state
        correctKinds(sight, time)
        val now = board!!
        if (now.isMine) return if (isMyTurn || isFollowed) State.MINE else State.THEIRS
        if (!isMyTurn) return State.THEIRS
        // Their piece will move, or mine just did. After so long, the screen must be right.
        if (still < if (sight.starts != 0) STILL_MS else TROUBLE_MS) return State.MOVING
        begin(if (sight.starts != 0) now.turned() else sight.board(mine, true), sight)
        return State.MINE
    }

    /** Plays what was played since the last time. Null when [board] is right again. */
    private fun catchUp(sight: DraughtsSight, isMyTurn: Boolean, still: Long, time: Long): State? {
        val known = board?.takeIf { it.rules == sight.rules && mine != 0 }
        // Another game begins: it looks like none of the boards that moves lead to.
        if (sight.starts != 0 && (known == null || !isSame(known, sight) || mine != sight.starts)) {
            if (still < STILL_MS) return State.MOVING
            mine = sight.starts
            begin(sight.board(mine, isMyTurn), sight)
            return null
        }
        if (known != null) {
            if (isSame(known, sight)) {
                if (going.isNotEmpty()) jumpTo(emptyList(), 0)
                inHandSince = 0
                arriving = null
                return null
            }
            // The one that is on its way may take its time.
            val coming = arriving
            if (coming != null && time - arrivingSince < ARRIVAL_MS && isComing(coming, sight, still)) return null
            val path = explain(known, sight)
            if (path != null) {
                if (still < patience(path, sight)) return State.MOVING
                play(path)
                arriving = null
                return null
            }
            announced(known, sight)?.let { moves ->
                play(moves)
                arriving = moves.last()
                arrivingSince = time
                return null
            }
            // One or more jumps of a longer move.
            if (goOn(known, sight)) {
                inHandSince = 0
                return if (known.isMine) null else State.MOVING
            }
            if (isUnderWay(known, sight)) {
                if (inHandSince == 0L) inHandSince = time
                if (time - inHandSince < if (isPutDown(known, sight) && still >= PUT_DOWN_MS) 0 else IN_HAND_MS) return State.MOVING
            } else inHandSince = 0
            // Some move was not what it looked like, such as a piece that was only held over a square.
            for (i in trail.indices.reversed()) {
                val before = trail[i]
                val other = if (isSame(before, sight)) emptyList() else explain(before, sight) ?: continue
                val isLast = i == trail.size - 1
                if (still < if (!isLast) DOUBT_MS else if (other.isEmpty()) STILL_MS else maxOf(STILL_MS, patience(other, sight, false))) return State.MOVING
                backTo(i)
                play(other)
                return null
            }
            if (trail.isNotEmpty() && trail.last().isMine && isUnderWay(trail.last(), sight)) {
                if (still >= STILL_MS) backTo(trail.size - 1)
                return State.MOVING
            }
        }
        if (still < if (known == null) NEW_MS else DOUBT_MS) return State.MOVING
        if (java.lang.Long.bitCount(sight.hidden) > MOST_HIDDEN) return State.MOVING
        // Another game, or one that was going on already.
        if (known == null || sight.board(mine, true).let { it.mine == 0L || it.theirs == 0L }) mine = sight.guess(isMyTurn)
        begin(sight.board(mine, isMyTurn), sight)
        if (isMyTurn) resume(sight)
        return null
    }

    private fun begin(b: DraughtsBoard, sight: DraughtsSight) {
        board = b
        version++
        quiet.clear()
        going = emptyList()
        done = 0
        trail.clear()
        explained.clear()
        isFollowed = false
        arriving = null
        inHandSince = 0
        oddSince = 0
        knownMarks = sight.marks.toSet()
        areNewMarks = false
        hasMarks = knownMarks.size == 2
    }

    private fun play(moves: List<DraughtsMove>) {
        if (moves.isEmpty()) return
        for (m in moves) {
            val b = board!!
            if (trail.size == LONGEST_TRAIL) trail.removeAt(0)
            trail.add(b)
            if (m.taken != 0L || (b.myMen or b.theirMen) and (1L shl m.from) != 0L) quiet.clear() else quiet.add(b)
            board = b.after(m)
        }
        explained.clear()
        going = emptyList()
        done = 0
        version++
        isFollowed = true
        knownMarks = moves.last().let { setOf(it.from, it.to) }
        areNewMarks = false
        inHandSince = 0
        oddSince = 0
    }

    /** The moves since then were not what they looked like. */
    private fun backTo(index: Int) {
        board = trail[index]
        while (trail.size > index) {
            val before = trail.removeAt(trail.size - 1)
            if (quiet.lastOrNull() == before) quiet.removeAt(quiet.size - 1)
        }
        explained.clear()
        arriving = null
        going = emptyList()
        done = 0
        version++
    }

    private fun jumpTo(some: List<DraughtsMove>, count: Int) {
        if (count == done && some == going) return
        going = some
        done = count
        version++
    }

    /** Our help started in the middle of a move: the last piece that moved is mine, and goes on. */
    private fun resume(sight: DraughtsSight) {
        val at = sight.marks.singleOrNull { sight.squares[it] * mine > 0 } ?: return
        going = board!!.moves().filter { it.from == at && it.taken != 0L }
    }

    /**
     * How long a picture that tells of these moves has to stay the same.
     * @param isNext see [isMarked]
     */
    private fun patience(path: List<DraughtsMove>, sight: DraughtsSight, isNext: Boolean = true) =
        if (isMarked(path.last(), sight, isNext)) 0 else if (hasMarks) UNMARKED_MS else STILL_MS

    /**
     * Whether the edges of the squares tell of this move.
     * @param isNext whether it comes after [board]: then they did not before
     */
    private fun isMarked(m: DraughtsMove, sight: DraughtsSight, isNext: Boolean = true): Boolean {
        if (!hasMarks || isNext && !areNewMarks) return false
        val marks = sight.marks.toSet()
        // What is over a square can hide its edges too.
        val out = if (marks.isEmpty()) sight.framed else sight.framed + sight.unclear
        if (isNext && marks - out == knownMarks - out) return false
        return marks - out == setOf(m.from, m.to) - out && marks.all { it == m.from || it == m.to }
    }

    // --- Comparing what is seen with what is known ---

    private fun mine(sight: DraughtsSight) = if (mine > 0) sight.light else sight.dark
    private fun theirs(sight: DraughtsSight) = if (mine > 0) sight.dark else sight.light

    /** One bit for each square where something else is seen. */
    private fun others(b: DraughtsBoard, sight: DraughtsSight) =
        (b.mine xor mine(sight) or (b.theirs xor theirs(sight))) and sight.hidden.inv()

    /** The kinds of the pieces do not count: see [correctKinds]. */
    private fun isSame(b: DraughtsBoard, sight: DraughtsSight) = others(b, sight) == 0L

    /** The moves that were played since this board, or null when none lead there or it is not clear which ones. */
    private fun explain(from: DraughtsBoard, sight: DraughtsSight): List<DraughtsMove>? =
        if (from in explained) explained[from] else findPath(from, sight).also { explained[from] = it }

    private fun findPath(from: DraughtsBoard, sight: DraughtsSight): List<DraughtsMove>? {
        for (count in 1..MOST_MOVES) {
            val found = ArrayList<List<DraughtsMove>>()
            collect(from, sight, count, ArrayList(), found)
            if (found.isEmpty()) continue
            // What is hidden can make several ones possible; the edges of the squares tell which one it was.
            val some = found.filter { isMarked(it.last(), sight, isNext = from === board) }.ifEmpty { found }
            return some.first().takeIf { some.size == 1 || some.map { path -> path.fold(from, DraughtsBoard::after) }.distinct().size == 1 }
        }
        return null
    }

    private fun collect(on: DraughtsBoard, sight: DraughtsSight, left: Int, way: ArrayList<DraughtsMove>, found: ArrayList<List<DraughtsMove>>) {
        for (m in on.moves()) {
            // The first one that moved is not where it was any more, unless another one came there.
            if (left == 1 && others(on, sight) ushr m.from and 1L == 0L && sight.hidden ushr m.from and 1L == 0L) continue
            val then = on.after(m)
            way.add(m)
            if (left > 1) collect(then, sight, left - 1, way, found) else if (isSame(then, sight)) found.add(ArrayList(way))
            way.removeAt(way.size - 1)
        }
    }

    /** The edges of the squares change as soon as a move is played, and the piece arrives later. */
    private fun announced(known: DraughtsBoard, sight: DraughtsSight): List<DraughtsMove>? {
        if (!hasMarks || sight.marks.isEmpty()) return null
        var best: List<DraughtsMove>? = null
        var least = MOST_STRANGE + 1
        var isOnly = true
        fun look(on: DraughtsBoard, first: DraughtsMove?) {
            for (m in on.moves()) {
                if (m.from == m.to || !isMarked(m, sight)) continue
                val strange = strange(on, m, sight)
                if (strange > least || strange > MOST_STRANGE) continue
                val path = listOfNotNull(first, m)
                if (strange < least) {
                    least = strange
                    best = path
                    isOnly = true
                } else if (path.fold(known, DraughtsBoard::after) != best!!.fold(known, DraughtsBoard::after)) isOnly = false
            }
        }
        look(known, null)
        if (least > 0) for (first in known.moves()) look(known.after(first), first)
        return best?.takeIf { isOnly }
    }

    /** How many squares are not as before this move, although it does not touch them. The piece has left, or there are too many. */
    private fun strange(on: DraughtsBoard, m: DraughtsMove, sight: DraughtsSight): Int {
        if ((sight.light or sight.dark) ushr m.from and 1L != 0L) return Int.MAX_VALUE
        return java.lang.Long.bitCount(others(on, sight) and way(on.rules, m).inv())
    }

    /** Where the piece of this move passes. */
    private fun way(rules: DraughtsRules, m: DraughtsMove): Long {
        var all = 1L shl m.from
        var at = m.from
        for (to in m.path) {
            val down = Integer.signum(rules.row(to) - rules.row(at))
            val right = Integer.signum(rules.column(to) - rules.column(at))
            var row = rules.row(at)
            var column = rules.column(at)
            while (row != rules.row(to)) {
                row += down
                column += right
                all = all or (1L shl rules.square(row, column))
            }
            at = to
        }
        return all
    }

    /** The piece that was told of has not arrived yet. When it stays somewhere else, it was another move. */
    private fun isComing(m: DraughtsMove, sight: DraughtsSight, still: Long): Boolean {
        val strange = strange(trail.last(), m, sight)
        return strange == 0 || strange <= MOST_STRANGE && (still < STUCK_MS || sight.hidden != 0L)
    }

    /** Some jumps of a move are done, and it is not over. */
    private fun goOn(known: DraughtsBoard, sight: DraughtsSight): Boolean {
        val moves = known.moves()
        for (jumps in (if (moves.isEmpty()) 0 else moves.maxOf { it.path.size } - 1) downTo 1) {
            val some = moves.filter { it.path.size > jumps && isHalfway(known, it, jumps, sight) }
            if (some.isEmpty()) continue
            if (known.isMine) jumpTo(some, jumps)
            return true
        }
        return false
    }

    /** What is taken may stay there until the end, or not. */
    private fun isHalfway(b: DraughtsBoard, m: DraughtsMove, jumps: Int, sight: DraughtsSight): Boolean {
        val own = if (b.isMine) b.mine else b.theirs
        val others = if (b.isMine) b.theirs else b.mine
        val ownSeen = if (b.isMine) mine(sight) else theirs(sight)
        val othersSeen = if (b.isMine) theirs(sight) else mine(sight)
        val at = 1L shl m.path[jumps - 1]
        val wrong = (own and (1L shl m.from).inv() or at xor ownSeen) or ((others xor othersSeen) and (m.taken and others and othersSeen.inv()).inv())
        return wrong and sight.hidden.inv() == 0L && ownSeen and at != 0L
    }

    /** One of those whose turn it is has left its square, and nothing else has changed: it is on its way, or I hold it. */
    private fun isUnderWay(known: DraughtsBoard, sight: DraughtsSight): Boolean {
        val own = if (known.isMine) known.mine else known.theirs
        val seen = if (known.isMine) mine(sight) else theirs(sight)
        val missing = own and seen.inv() and sight.hidden.inv()
        val rest = others(known, sight) and missing.inv()
        return java.lang.Long.bitCount(missing) == 1 && java.lang.Long.bitCount(rest) <= MOST_STRANGE
    }

    /** What left its square can be read on another one: then nobody holds it. */
    private fun isPutDown(known: DraughtsBoard, sight: DraughtsSight) = sight.hidden == 0L && others(known, sight).let { it and (it - 1) != 0L }

    /** When we did not see it from the start, some piece can be of another kind than we thought. */
    private fun correctKinds(sight: DraughtsSight, time: Long) {
        val b = board!!
        val free = sight.hidden.inv()
        val men = (b.myKings or b.theirKings) and sight.men and free
        val kings = (b.myMen or b.theirMen) and sight.kings and free
        if (men or kings == 0L || arriving != null || going.isNotEmpty()) {
            oddSince = 0
            return
        }
        if (oddSince == 0L) oddSince = time
        if (time - oddSince < ODD_MS) return
        oddSince = 0
        board = DraughtsBoard(
            b.rules, b.myMen and kings.inv() or (b.myKings and men), b.myKings and men.inv() or (b.myMen and kings),
            b.theirMen and kings.inv() or (b.theirKings and men), b.theirKings and men.inv() or (b.theirMen and kings), b.isMine
        )
        trail.clear()
        explained.clear()
        version++
    }

    private companion object {
        /** What moves goes from one square to the next faster than that. */
        const val STILL_MS = 80L
        /** For a move that the game did not mark, when it marks the others. */
        const val UNMARKED_MS = 250L
        /** For a game that was going on before we looked. */
        const val NEW_MS = 250L
        /** Before trusting something strange. */
        const val DOUBT_MS = 450L
        const val TROUBLE_MS = 3000L
        const val ODD_MS = 300L
        /** The longest way that a piece takes; it never stops for so long. */
        const val ARRIVAL_MS = 1500L
        const val STUCK_MS = 200L
        /** How long somebody holds a piece, and how long without moving. */
        const val IN_HAND_MS = 10_000L
        const val PUT_DOWN_MS = 800L
        /** The game can go that far while we are not looking. */
        const val MOST_MOVES = 3
        /** A piece on its way is over two dark squares at most. */
        const val MOST_STRANGE = 2
        const val MOST_HIDDEN = 2
        const val LONGEST_TRAIL = 4
    }
}
