package com.watamote.plato.core

/**
 * The rules of draughts. Only the dark squares are used: they are numbered row by row, from the top
 * left of the screen. I play upwards, the other one downwards.
 * @param size squares in a row
 * @param isInternational kings go as far as they want, men also take backwards, and whoever can take has to
 * take as many as possible; otherwise kings go one square, and any way to take may be chosen
 */
enum class DraughtsRules(val size: Int, val isInternational: Boolean) {
    ENGLISH(8, false), INTERNATIONAL(10, true);

    val half = size / 2
    val squares = size * half
    /** Rows full of men at the start. */
    val menRows = half - 1
    val men = menRows * half

    fun row(square: Int) = square / half
    /** The square at the bottom left is dark. */
    fun column(square: Int) = 2 * (square % half) + if ((row(square) + size - 1) % 2 == 0) 0 else 1
    /** The number of a dark square, or -1. */
    fun square(row: Int, column: Int) =
        if (row !in 0 until size || column !in 0 until size || (row + column + size) % 2 == 0) -1 else row * half + column / 2

    /** The squares next to each one, up left, up right, down left and down right, or -1. */
    internal val next = IntArray(squares * 4) { i ->
        square(row(i / 4) + if (i % 4 < 2) -1 else 1, column(i / 4) + if (i % 2 == 0) -1 else 1)
    }
    internal val top = (1L shl half) - 1
    internal val bottom = top shl squares - half

    // Every other row starts with a dark square, in the left column. The others end with one, in the right column.
    private val leftRows = rows { column(it * half) == 0 }
    private val rightRows = rows { column(it * half) != 0 }
    private val leftColumn = (0 until size).fold(0L) { all, r -> all or (1L shl r * half) } and leftRows
    private val rightColumn = (0 until size).fold(0L) { all, r -> all or (1L shl r * half + half - 1) } and rightRows
    private val notLeft = leftRows and leftColumn.inv()
    private val notRight = rightRows and rightColumn.inv()

    private fun rows(isIn: (Int) -> Boolean) = (0 until size).filter(isIn).fold(0L) { all, r -> all or (top shl r * half) }

    // All these squares, one step further.
    internal fun upLeft(b: Long) = b and notLeft ushr half + 1 or (b and rightRows ushr half)
    internal fun upRight(b: Long) = b and leftRows ushr half or (b and notRight ushr half - 1)
    internal fun downLeft(b: Long) = (b and notLeft shl half - 1 or (b and rightRows shl half)) and board
    internal fun downRight(b: Long) = (b and leftRows shl half or (b and notRight shl half + 1)) and board
    private val board = (1L shl squares) - 1

    /** Whether one of those can take; not for kings that go far. */
    internal fun canTake(men: Long, kings: Long, others: Long, free: Long, isUp: Boolean): Boolean {
        val up = if (isUp || isInternational) men or kings else kings
        val down = if (!isUp || isInternational) men or kings else kings
        return (upLeft(upLeft(up) and others) or upRight(upRight(up) and others) or
            downLeft(downLeft(down) and others) or downRight(downRight(down) and others)) and free != 0L
    }

    /** Whether one of those can go to a free square next to it. */
    internal fun canStep(men: Long, kings: Long, free: Long, isUp: Boolean): Boolean {
        val up = if (isUp) men or kings else kings
        val down = if (isUp) kings else men or kings
        return (upLeft(up) or upRight(up) or downLeft(down) or downRight(down)) and free != 0L
    }

    internal fun free(busy: Long) = busy.inv() and board
}

/** What is on the board, each square being one bit. [isMine] tells whose turn it is. */
data class DraughtsBoard(val rules: DraughtsRules, val myMen: Long, val myKings: Long, val theirMen: Long, val theirKings: Long, val isMine: Boolean) {
    val mine get() = myMen or myKings
    val theirs get() = theirMen or theirKings

    /** 1 and 2 for a man and a king of mine, -1 and -2 for the other player, 0 for nothing. */
    operator fun get(square: Int): Int {
        val bit = 1L shl square
        return if (myMen and bit != 0L) 1 else if (myKings and bit != 0L) 2 else if (theirMen and bit != 0L) -1 else if (theirKings and bit != 0L) -2 else 0
    }

    fun turned() = copy(isMine = !isMine)

    fun moves(): List<DraughtsMove> = DraughtsMoves(rules).run {
        find(this@DraughtsBoard)
        // The same one can be found in several ways.
        (0 until count).map { DraughtsMove(from[it], to[it], taken[it], path(it)) }.distinctBy { Triple(it.from, it.to, it.taken) }
    }

    fun after(m: DraughtsMove): DraughtsBoard {
        val gone = (1L shl m.from).inv()
        val there = 1L shl m.to
        return if (isMine) {
            val isKing = myKings and (1L shl m.from) != 0L || there and rules.top != 0L
            copy(myMen = myMen and gone or if (isKing) 0 else there, myKings = myKings and gone or if (isKing) there else 0,
                theirMen = theirMen and m.taken.inv(), theirKings = theirKings and m.taken.inv(), isMine = false)
        } else {
            val isKing = theirKings and (1L shl m.from) != 0L || there and rules.bottom != 0L
            copy(theirMen = theirMen and gone or if (isKing) 0 else there, theirKings = theirKings and gone or if (isKing) there else 0,
                myMen = myMen and m.taken.inv(), myKings = myKings and m.taken.inv(), isMine = true)
        }
    }

    override fun toString() = (0 until rules.size).joinToString("\n") { r ->
        (0 until rules.size).joinToString("") { c -> rules.square(r, c).let { if (it < 0) " " else "X.ox"[get(it).coerceAtLeast(-1) + 1].let { k -> if (get(it) == -2) 'W' else if (get(it) == -1) 'w' else if (get(it) == 2) 'M' else if (get(it) == 1) 'm' else '.' } }.toString() }
    }

    companion object {
        fun start(rules: DraughtsRules, isMine: Boolean): DraughtsBoard {
            val men = (1L shl rules.men) - 1
            return DraughtsBoard(rules, men shl rules.squares - rules.men, 0, men, 0, isMine)
        }
    }
}

/** @param path the squares where it lands, the last one included */
data class DraughtsMove(val from: Int, val to: Int, val taken: Long, val path: List<Int>) {
    val count get() = java.lang.Long.bitCount(taken)
}

/** Lists the moves without creating anything: one of these for each depth of a search. */
internal class DraughtsMoves(private val rules: DraughtsRules) {
    var count = 0
        private set
    val from = IntArray(MOST)
    val to = IntArray(MOST)
    val taken = LongArray(MOST)
    /** The squares on the way. */
    private val ways = Array(MOST) { ByteArray(LONGEST) }
    private val lengths = IntArray(MOST)
    private val way = ByteArray(LONGEST)

    private var mine = 0L
    private var theirs = 0L
    private var isMe = false
    private var most = 0

    fun path(i: Int) = ways[i].take(lengths[i]).map { it.toInt() }

    val isTaking get() = count > 0 && taken[0] != 0L

    fun find(b: DraughtsBoard) = if (b.isMine) find(b.myMen, b.myKings, b.theirs, true) else find(b.theirMen, b.theirKings, b.mine, false)

    /** @param isMe whether those who move are the ones who go upwards */
    fun find(men: Long, kings: Long, others: Long, isMe: Boolean) {
        count = 0
        most = 0
        mine = men or kings
        theirs = others
        this.isMe = isMe
        val free = rules.free(men or kings or others)
        if (rules.canTake(men, if (rules.isInternational) 0 else kings, others, free, isMe)) {
            each(men) { s -> take(s, s, false, 0, 0) }
            each(kings) { s -> take(s, s, true, 0, 0) }
        } else if (rules.isInternational) each(kings) { s -> take(s, s, true, 0, 0) }
        if (count > 0) return
        val busy = mine or theirs
        val forward = if (isMe) 0 else 2
        each(men) { s -> for (d in forward..forward + 1) rules.next[4 * s + d].let { if (it >= 0 && busy ushr it and 1L == 0L) add(s, it) } }
        each(kings) { s ->
            for (d in 0..3) {
                var at = rules.next[4 * s + d]
                while (at >= 0 && busy ushr at and 1L == 0L) {
                    add(s, at)
                    if (!rules.isInternational) break
                    at = rules.next[4 * at + d]
                }
            }
        }
    }

    /** Leaves the others out. */
    fun keep(some: List<DraughtsMove>) {
        var n = 0
        for (i in 0 until count) {
            if (some.none { it.from == from[i] && it.to == to[i] && it.taken == taken[i] }) continue
            from[n] = from[i]
            to[n] = to[i]
            taken[n] = taken[i]
            System.arraycopy(ways[i], 0, ways[n], 0, LONGEST)
            lengths[n++] = lengths[i]
        }
        count = n
    }

    private inline fun each(bits: Long, action: (Int) -> Unit) {
        var left = bits
        while (left != 0L) {
            action(java.lang.Long.numberOfTrailingZeros(left))
            left = left and left - 1
        }
    }

    /** Goes on taking from [at]. What is taken stays on the board until the end, and cannot be taken twice. */
    private fun take(start: Int, at: Int, isKing: Boolean, gone: Long, length: Int) {
        val busy = (mine or theirs) and (1L shl start).inv()
        val next = rules.next
        var goesOn = false
        val first = if (isKing || rules.isInternational || isMe) 0 else 2
        val last = if (isKing || rules.isInternational || !isMe) 3 else 1
        for (d in first..last) {
            var over = next[4 * at + d]
            if (isKing && rules.isInternational) while (over >= 0 && busy ushr over and 1L == 0L) over = next[4 * over + d]
            if (over < 0) continue
            val bit = 1L shl over
            if (theirs and bit == 0L || gone and bit != 0L) continue
            var end = next[4 * over + d]
            while (end >= 0 && busy ushr end and 1L == 0L) {
                goesOn = true
                if (length < LONGEST) way[length] = end.toByte()
                // An English man that becomes a king stops there.
                val stops = !isKing && !rules.isInternational && (1L shl end) and (if (isMe) rules.top else rules.bottom) != 0L
                if (stops) done(start, end, gone or bit, length + 1) else take(start, end, isKing, gone or bit, length + 1)
                if (!isKing || !rules.isInternational) break
                end = next[4 * end + d]
            }
        }
        if (!goesOn && length > 0) done(start, at, gone, length)
    }

    private fun done(start: Int, end: Int, gone: Long, length: Int) {
        if (rules.isInternational) {
            val n = java.lang.Long.bitCount(gone)
            if (n < most) return
            if (n > most) count = 0
            most = n
            for (i in 0 until count) if (from[i] == start && to[i] == end && taken[i] == gone) return
        }
        if (count == MOST) return
        System.arraycopy(way, 0, ways[count], 0, minOf(length, LONGEST))
        lengths[count] = minOf(length, LONGEST)
        from[count] = start
        to[count] = end
        taken[count++] = gone
    }

    private fun add(start: Int, end: Int) {
        ways[count][0] = end.toByte()
        lengths[count] = 1
        from[count] = start
        to[count] = end
        taken[count++] = 0
    }

    companion object {
        /** More than any position has. */
        const val MOST = 160
        private const val LONGEST = 20
    }
}
