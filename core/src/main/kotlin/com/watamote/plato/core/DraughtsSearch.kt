package com.watamote.plato.core

import kotlin.math.abs

/**
 * @param moves what both would play from now on, the best move first
 * @param score for whoever plays, in hundredths of a man; above [DraughtsSearch.SURE] the game is won
 */
class DraughtsLine(val moves: List<DraughtsMove>, val score: Int, val depth: Int) {
    val isWon get() = score > DraughtsSearch.SURE
    val isLost get() = score < -DraughtsSearch.SURE
}

/** What was found about positions, shared by all those who search. */
internal class DraughtsTable {
    private val keys = LongArray(SIZE)
    private val values = LongArray(SIZE)

    /** What is known, or 0. Two threads may write at the same time: then the key does not fit any more. */
    fun get(key: Long): Long {
        val at = (key and MASK).toInt()
        val value = values[at]
        return if (keys[at] xor value == key) value else 0
    }

    fun put(key: Long, value: Long) {
        val at = (key and MASK).toInt()
        values[at] = value
        keys[at] = key xor value
    }

    fun clear() = values.fill(0)

    private companion object {
        const val SIZE = 1 shl 19
        const val MASK = (SIZE - 1).toLong()
    }
}

/**
 * Looks for the best move: both players always do their best, and every fight is played to its end.
 * @param threads how many think together
 */
class DraughtsSearch internal constructor(private val rules: DraughtsRules, threads: Int, private val judge: DraughtsJudge) {
    constructor(rules: DraughtsRules, threads: Int = 1) : this(rules, threads, DraughtsJudge.of(rules))

    private val table = DraughtsTable()
    private val players = List(threads) { Player(it) }
    internal val nodes get() = players.sumOf { it.nodes.toLong() }

    /**
     * @param past positions that were there already: coming back to them wins nothing
     * @param among the only moves to choose from, if not all of them
     * @param isQuick to stop earlier when it keeps on finding the same move
     */
    fun think(
        board: DraughtsBoard, budget: Budget, past: Collection<DraughtsBoard> = emptyList(), deepest: Int = MOST_DEPTH, among: List<DraughtsMove> = emptyList(),
        isQuick: Boolean = false
    ): DraughtsLine? {
        val moves = among.ifEmpty { board.moves() }
        if (moves.isEmpty()) return null
        val seen = LongArray(past.size).also { keys -> past.forEachIndexed { i, b -> keys[i] = key(b.myMen, b.myKings, b.theirMen, b.theirKings, b.isMine) } }
        val mine = budget.part(Long.MAX_VALUE / 2_000_000)
        players.forEach { it.begin(board, seen, mine, among) }
        // The others fill the table with what the first one will need.
        val helpers = players.drop(1).map { p -> Thread { p.run(deepest) }.apply { priority = Thread.currentThread().priority; start() } }
        val first = players[0]
        first.run(deepest, if (isQuick) budget.part(budget.left * 2 / 5) else null)
        mine.stop()
        helpers.forEach { it.join() }
        return DraughtsLine(line(board, first.best ?: moves[0]), first.score, first.depth)
    }

    /** What comes after the first move, as far as it is known. */
    private fun line(board: DraughtsBoard, first: DraughtsMove): List<DraughtsMove> {
        val all = arrayListOf(first)
        var b = board.after(first)
        val seen = hashSetOf(board)
        while (all.size < 12 && seen.add(b)) {
            val value = table.get(key(b.myMen, b.myKings, b.theirMen, b.theirKings, b.isMine))
            if (value == 0L) break
            val m = b.moves().getOrNull(b.moveAt(value)) ?: break
            all.add(m)
            b = b.after(m)
        }
        return all
    }

    private fun DraughtsBoard.moveAt(value: Long): Int {
        val from = (value ushr 40 and 63).toInt()
        val to = (value ushr 46 and 63).toInt()
        return moves().indexOfFirst { it.from == from && it.to == to }
    }

    /** One thread. */
    private inner class Player(private val number: Int) {
        private lateinit var board: DraughtsBoard
        private lateinit var budget: Budget
        private var among = emptyList<DraughtsMove>()
        private val lists = arrayOfNulls<DraughtsMoves>(MOST_PLIES + 1)
        /** Positions since the start, to notice when one comes back. */
        private var keys = LongArray(0)
        private var start = 0
        /** How often a quiet move was the best one. */
        private val history = Array(2) { IntArray(rules.squares * rules.squares) }
        private val order = Array(MOST_PLIES + 1) { IntArray(DraughtsMoves.MOST) }
        var nodes = 0
            private set

        var best: DraughtsMove? = null
        var score = 0
        var depth = 0

        fun begin(board: DraughtsBoard, past: LongArray, budget: Budget, among: List<DraughtsMove>) {
            this.board = board
            this.among = among
            this.budget = budget
            start = past.size
            if (keys.size < start + MOST_PLIES + 2) keys = LongArray(start + 2 * MOST_PLIES)
            past.copyInto(keys)
            for (h in history) for (i in h.indices) h[i] = h[i] shr 3
            best = null
            score = 0
            depth = 0
        }

        /** @param enough when this is over, the same move for [STEADY] depths is good enough */
        fun run(deepest: Int, enough: Budget? = null) {
            try {
                var guess = 0
                var steady = 0
                for (d in 1..deepest) {
                    if (number % 2 == 1 && d > 1 && d % 2 == 0 && d + 1 <= deepest) continue
                    // Most often the answer is close to the previous one.
                    var wide = 40
                    while (true) {
                        val low = if (d < 4) -WIN else maxOf(-WIN, guess - wide)
                        val high = if (d < 4) WIN else minOf(WIN, guess + wide)
                        val found = search(board.myMen, board.myKings, board.theirMen, board.theirKings, board.isMine, low, high, d * PLY, 0)
                        if (found <= low && low > -WIN || found >= high && high < WIN) {
                            guess = found
                            wide *= 4
                            if (wide > 1000) wide = 2 * WIN
                            continue
                        }
                        guess = found
                        break
                    }
                    steady = if (top == best && abs(guess - score) < CALM) steady + 1 else 0
                    best = top
                    score = guess
                    depth = d
                    if (enough != null && steady >= STEADY && enough.isOver) break
                    if (abs(guess) > SURE && WIN - abs(guess) <= d) break
                }
            } catch (e: OutOfTime) {
                // the last complete depth counts
            }
        }

        private var top: DraughtsMove? = null

        /**
         * @param myMen of the one who goes upwards
         * @param isMine whether that one plays now; the score is for the one who plays
         */
        private fun search(myMen: Long, myKings: Long, theirMen: Long, theirKings: Long, isMine: Boolean, from: Int, to: Int, left: Int, ply: Int): Int {
            if (++nodes and 1023 == 0) budget.check()
            if (ply > 0 && -WIN + ply >= to) return -WIN + ply
            if (left <= 0) {
                // Quiet: there are no more fights to follow.
                val men = if (isMine) myMen else theirMen
                val kings = if (isMine) myKings else theirKings
                val others = if (isMine) theirMen or theirKings else myMen or myKings
                val free = rules.free(men or kings or others)
                if ((kings == 0L || !rules.isInternational) && !rules.canTake(men, kings, others, free, isMine)) {
                    return if (rules.canStep(men, kings, free, isMine)) judge.worth(myMen, myKings, theirMen, theirKings, isMine) else -WIN + ply
                }
            }
            val key = key(myMen, myKings, theirMen, theirKings, isMine)
            // Only kings can come back.
            if (ply > 0 && myKings or theirKings != 0L) {
                var i = start + ply - 2
                while (i >= 0) {
                    if (keys[i] == key) return 0
                    i--
                }
            }
            keys[start + ply] = key
            val known = table.get(key)
            var first = -1
            if (known != 0L) {
                first = (known ushr 40).toInt() and 0xfff
                val kind = (known ushr 32).toInt() and 3
                if (ply > 0 && (known ushr 34).toInt() and 63 >= minOf(63, maxOf(0, left / PLY))) {
                    var value = known.toInt()
                    if (value > SURE) value -= ply else if (value < -SURE) value += ply
                    if (kind == EXACT || kind == LEAST && value >= to || kind == MOST && value <= from) return value
                }
            }
            val list = lists[ply] ?: DraughtsMoves(rules).also { lists[ply] = it }
            if (isMine) list.find(myMen, myKings, theirMen or theirKings, true) else list.find(theirMen, theirKings, myMen or myKings, false)
            if (list.count == 0) return -WIN + ply
            val taking = list.isTaking
            if (left <= 0 && !taking || ply >= MOST_PLIES) return judge.worth(myMen, myKings, theirMen, theirKings, isMine)
            if (ply == 0 && among.isNotEmpty()) list.keep(among)
            val count = list.count
            sort(list, ply, first, isMine)

            var low = from
            var bestScore = -WIN
            var bestMove = -1
            // When there is nothing to choose, it costs nothing to look further.
            val rest = if (count == 1) left else left - PLY
            val order = order[ply]
            for (n in 0 until count) {
                val i = order[n]
                val a = list.from[i]
                val b = list.to[i]
                val taken = list.taken[i]
                val gone = (1L shl a).inv()
                val there = 1L shl b
                var mm = myMen
                var mk = myKings
                var tm = theirMen
                var tk = theirKings
                if (isMine) {
                    if (mk and gone.inv() != 0L || there and rules.top != 0L) mk = mk and gone or there else mm = mm or there
                    mm = mm and gone
                    tm = tm and taken.inv()
                    tk = tk and taken.inv()
                } else {
                    if (tk and gone.inv() != 0L || there and rules.bottom != 0L) tk = tk and gone or there else tm = tm or there
                    tm = tm and gone
                    mm = mm and taken.inv()
                    mk = mk and taken.inv()
                }
                var value: Int
                if (n == 0) value = -search(mm, mk, tm, tk, !isMine, -to, -low, rest, ply + 1)
                else {
                    // Those that come late are seldom good: less deep at first.
                    val less = if (!taking && left >= 3 * PLY && n >= 3) (if (n >= 7) 2 * PLY else PLY) else 0
                    value = -search(mm, mk, tm, tk, !isMine, -low - 1, -low, rest - less, ply + 1)
                    if (value > low && less > 0) value = -search(mm, mk, tm, tk, !isMine, -low - 1, -low, rest, ply + 1)
                    if (value > low && value < to) value = -search(mm, mk, tm, tk, !isMine, -to, -low, rest, ply + 1)
                }
                if (value > bestScore) {
                    bestScore = value
                    bestMove = a or (b shl 6)
                    if (ply == 0 && value > low) top = DraughtsMove(a, b, taken, list.path(i))
                    if (value > low) low = value
                    if (low >= to) {
                        if (!taking) {
                            val h = history[if (isMine) 0 else 1]
                            val at = a * rules.squares + b
                            h[at] += (left / PLY) * (left / PLY)
                            if (h[at] > 1 shl 24) for (k in h.indices) h[k] = h[k] shr 2
                        }
                        break
                    }
                }
            }
            val stored = if (bestScore > SURE) bestScore + ply else if (bestScore < -SURE) bestScore - ply else bestScore
            val kind = if (bestScore >= to) LEAST else if (bestScore > from) EXACT else MOST
            table.put(key, (stored.toLong() and 0xffffffffL) or (kind.toLong() shl 32) or (minOf(63, maxOf(0, left / PLY)).toLong() shl 34) or (bestMove.toLong() shl 40) or (1L shl 60))
            return bestScore
        }

        private fun sort(list: DraughtsMoves, ply: Int, first: Int, isMine: Boolean) {
            val order = order[ply]
            val h = history[if (isMine) 0 else 1]
            for (i in 0 until list.count) {
                val a = list.from[i]
                val b = list.to[i]
                val worth = if (a or (b shl 6) == first) Int.MAX_VALUE else if (list.taken[i] != 0L) (1 shl 26) + java.lang.Long.bitCount(list.taken[i]) else h[a * rules.squares + b]
                // Each one goes to its place among those before it.
                var at = i
                while (at > 0 && worths[order[at - 1]] < worth) {
                    order[at] = order[at - 1]
                    at--
                }
                order[at] = i
                worths[i] = worth
            }
        }

        private val worths = IntArray(DraughtsMoves.MOST)
    }

    companion object {
        private const val STEADY = 3
        /** In hundredths of a man: with more than that, something was found. */
        private const val CALM = 30
        const val WIN = 30_000
        const val SURE = 29_000
        private const val PLY = 2
        private const val MOST_DEPTH = 60
        private const val MOST_PLIES = 120
        private const val EXACT = 1
        private const val LEAST = 2
        private const val MOST = 3

        internal fun key(a: Long, b: Long, c: Long, d: Long, isMine: Boolean): Long {
            var h = a * -0x61c8864680b583ebL
            h = (h xor (h ushr 29) xor b) * -0x4b47d0c5f5a4d9b1L
            h = (h xor (h ushr 31) xor c) * -0x3b314601e57a13adL
            h = (h xor (h ushr 30) xor d) * -0x6b2fb644ecceee15L
            h = h xor (h ushr 32)
            return if (isMine) h else h.inv()
        }
    }
}
