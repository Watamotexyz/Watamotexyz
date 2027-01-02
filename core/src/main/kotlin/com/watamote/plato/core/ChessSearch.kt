package com.watamote.plato.core

import kotlin.math.abs

/**
 * What a player should do, and what comes next if nobody makes a mistake.
 * @param moves the first one is to be played now
 * @param score for the player to move, in hundredths of a pawn
 * @param mateIn in how many moves the player to move wins, or is lost when negative; 0 when unknown
 */
class ChessLine(val moves: List<Int>, val score: Int, val mateIn: Int, val depth: Int)

/**
 * A small chess player, for phones where [ChessEngine] cannot run. It looks at every move and every
 * answer, deeper and deeper, until there is no time left.
 */
class ChessSearch {
    private val keys = LongArray(SIZE)
    private val moves = IntArray(SIZE)
    /** Score, depth, and whether the score is exact (0), at least that (1) or at most that (2). */
    private val results = IntArray(SIZE)

    private val lists = Array(MOST_PLIES + 1) { IntArray(ChessBoard.MOST_MOVES) }
    private val orders = Array(MOST_PLIES + 1) { IntArray(ChessBoard.MOST_MOVES) }
    private val killers = Array(MOST_PLIES + 1) { IntArray(2) }
    private val useful = Array(2) { IntArray(64 * 64) }
    private val best = IntArray(MOST_PLIES + 1)
    private lateinit var board: ChessBoard
    private lateinit var budget: Budget
    private var nodes = 0

    fun think(on: ChessBoard, budget: Budget, mostDepth: Int = 40): ChessLine? {
        val legal = on.legalMoves()
        if (legal.isEmpty()) return null
        board = on
        this.budget = budget
        val start = on.played
        for (side in useful) side.fill(0)
        for (k in killers) k.fill(0)
        var found = ChessLine(listOf(legal[0]), 0, 0, 0)
        try {
            for (depth in 1..mostDepth) {
                val score = search(depth, -ENDLESS, ENDLESS, 0, false)
                found = ChessLine(line(best[0], depth), score, mateIn(score), depth)
                if (abs(score) > MATE - 2 * depth || legal.size == 1 && depth >= 4) break
            }
        } catch (e: OutOfTime) {
            while (on.played > start) on.undo()
        }
        return found
    }

    private fun mateIn(score: Int) = if (score > MATE - 500) (MATE - score + 1) / 2 else if (score < 500 - MATE) -(MATE + score + 1) / 2 else 0

    /** What is expected, as far as it was remembered. */
    private fun line(first: Int, depth: Int): List<Int> {
        val out = ArrayList<Int>()
        var move = first
        while (out.size < depth && move != 0 && board.isLegal(move)) {
            out.add(move)
            board.play(move)
            val at = index(board.key)
            move = if (keys[at] == board.key) moves[at] else 0
        }
        repeat(out.size) { board.undo() }
        return out
    }

    private fun index(key: Long) = key.toInt() and (SIZE - 1)

    private fun search(depth: Int, from: Int, beta: Int, ply: Int, canPass: Boolean): Int {
        if (++nodes and 511 == 0) budget.check()
        if (ply > 0 && (board.repetitions() > 0 || board.quiet >= 100 || board.isDead())) return 0
        val isCheck = board.isCheck
        val left = if (isCheck) depth + 1 else depth
        if (left <= 0 || ply >= MOST_PLIES) return settle(from, beta, ply)

        var alpha = from
        val at = index(board.key)
        var first = 0
        if (keys[at] == board.key) {
            first = moves[at]
            val known = results[at]
            if (ply > 0 && (known shr 2 and 0xff) >= left) {
                val score = fromRoot(known shr 10, ply)
                when (known and 3) {
                    0 -> return score
                    1 -> if (score >= beta) return score
                    else -> if (score <= alpha) return score
                }
            }
        }
        // If even doing nothing is too good for the other one, they will not let that happen.
        if (canPass && !isCheck && left >= 3 && beta < MATE - 500 && hasPieces() && evaluate() >= beta) {
            board.pass()
            val score = -search(left - 3, -beta, 1 - beta, ply + 1, false)
            board.undo()
            if (score >= beta) return beta
        }

        val list = lists[ply]
        val n = sort(list, board.candidates(list), ply, first)
        var top = -ENDLESS
        var choice = 0
        var count = 0
        for (i in 0 until n) {
            val move = pick(list, ply, i, n)
            val isQuiet = board.taken(move) == 0 && Chess.promotion(move) == 0
            board.play(move)
            if (board.isAttacked(board.king(-board.side), board.side)) {
                board.undo()
                continue
            }
            count++
            var score: Int
            if (count == 1) score = -search(left - 1, -beta, -alpha, ply + 1, true)
            else {
                // The first moves are the best ones most of the time.
                val less = if (count > 3 && left >= 3 && isQuiet && !isCheck) 1 + count / 10 else 0
                score = -search(left - 1 - less, -alpha - 1, -alpha, ply + 1, true)
                if (score > alpha && (less > 0 || score < beta)) score = -search(left - 1, -beta, -alpha, ply + 1, true)
            }
            board.undo()
            if (score > top) {
                top = score
                choice = move
                if (ply == 0) best[0] = move
            }
            if (top > alpha) alpha = top
            if (alpha >= beta) {
                if (isQuiet) {
                    if (killers[ply][0] != move) {
                        killers[ply][1] = killers[ply][0]
                        killers[ply][0] = move
                    }
                    val side = useful[if (board.side > 0) 0 else 1]
                    side[move and 4095] = minOf(side[move and 4095] + left * left, 1_000_000)
                }
                break
            }
        }
        if (count == 0) return if (isCheck) ply - MATE else 0
        keys[at] = board.key
        moves[at] = choice
        results[at] = (toRoot(top, ply) shl 10) or (minOf(left, 255) shl 2) or if (top >= beta) 1 else if (top > from) 0 else 2
        return top
    }

    /** The distance to mate is remembered from the position, not from the start of the search. */
    private fun toRoot(score: Int, ply: Int) = if (score > MATE - 500) score + ply else if (score < 500 - MATE) score - ply else score
    private fun fromRoot(score: Int, ply: Int) = if (score > MATE - 500) score - ply else if (score < 500 - MATE) score + ply else score

    /** Goes on until there is nothing more to take. */
    private fun settle(from: Int, beta: Int, ply: Int): Int {
        if (++nodes and 511 == 0) budget.check()
        val now = evaluate()
        if (now >= beta || ply >= MOST_PLIES) return now
        var alpha = maxOf(from, now)
        var top = now
        val list = lists[ply]
        val n = sort(list, board.candidates(list, onlyTaking = true), ply, 0)
        for (i in 0 until n) {
            val move = pick(list, ply, i, n)
            if (now + VALUES[abs(board.taken(move))] + 200 + 800 * (Chess.promotion(move) / Chess.QUEEN) < alpha) continue
            board.play(move)
            if (board.isAttacked(board.king(-board.side), board.side)) {
                board.undo()
                continue
            }
            val score = -settle(-beta, -alpha, ply + 1)
            board.undo()
            if (score > top) top = score
            if (top > alpha) alpha = top
            if (alpha >= beta) break
        }
        return top
    }

    private fun sort(list: IntArray, n: Int, ply: Int, first: Int): Int {
        val side = useful[if (board.side > 0) 0 else 1]
        for (i in 0 until n) {
            val move = list[i]
            val taken = abs(board.taken(move))
            orders[ply][i] = when {
                move == first -> Int.MAX_VALUE
                taken != 0 || Chess.promotion(move) != 0 -> 10_000_000 + 1000 * (taken + Chess.promotion(move)) - abs(board[Chess.from(move)])
                move == killers[ply][0] -> 5_000_001
                move == killers[ply][1] -> 5_000_000
                else -> side[move and 4095]
            }
        }
        return n
    }

    private fun pick(list: IntArray, ply: Int, i: Int, n: Int): Int {
        val order = orders[ply]
        var top = i
        for (j in i + 1 until n) if (order[j] > order[top]) top = j
        val move = list[top]
        list[top] = list[i]
        order[top] = order[i]
        return move
    }

    private fun hasPieces(): Boolean {
        for (s in 0 until 64) if (board[s] * board.side in Chess.KNIGHT..Chess.QUEEN) return true
        return false
    }

    /** For the player to move. */
    private fun evaluate(): Int {
        var sum = 0
        var heavy = 0
        for (s in 0 until 64) {
            val kind = abs(board[s])
            if (kind in Chess.KNIGHT..Chess.QUEEN) heavy += Chess.WORTH[kind]
        }
        val isEnd = heavy <= 26
        for (s in 0 until 64) {
            val piece = board[s]
            if (piece == 0) continue
            val kind = abs(piece)
            // The tables are written as white sees them, from the top.
            val place = PLACES[if (kind == Chess.KING && isEnd) 7 else kind][if (piece > 0) s xor 56 else s]
            sum += if (piece > 0) VALUES[kind] + place else -VALUES[kind] - place
        }
        return sum * board.side + 10
    }

    private companion object {
        const val SIZE = 1 shl 19
        const val MOST_PLIES = 60
        const val MATE = 100_000
        const val ENDLESS = 200_000
        val VALUES = intArrayOf(0, 100, 320, 330, 500, 900, 0)

        /** Where each piece is at its best, after the "simplified evaluation function" of Tomasz Michniewski. */
        val PLACES = arrayOf(
            "",
            "0 0 0 0 0 0 0 0 50 50 50 50 50 50 50 50 10 10 20 30 30 20 10 10 5 5 10 25 25 10 5 5 0 0 0 20 20 0 0 0 " +
                "5 -5 -10 0 0 -10 -5 5 5 10 10 -20 -20 10 10 5 0 0 0 0 0 0 0 0",
            "-50 -40 -30 -30 -30 -30 -40 -50 -40 -20 0 0 0 0 -20 -40 -30 0 10 15 15 10 0 -30 -30 5 15 20 20 15 5 -30 " +
                "-30 0 15 20 20 15 0 -30 -30 5 10 15 15 10 5 -30 -40 -20 0 5 5 0 -20 -40 -50 -40 -30 -30 -30 -30 -40 -50",
            "-20 -10 -10 -10 -10 -10 -10 -20 -10 0 0 0 0 0 0 -10 -10 0 5 10 10 5 0 -10 -10 5 5 10 10 5 5 -10 " +
                "-10 0 10 10 10 10 0 -10 -10 10 10 10 10 10 10 -10 -10 5 0 0 0 0 5 -10 -20 -10 -10 -10 -10 -10 -10 -20",
            "0 0 0 0 0 0 0 0 5 10 10 10 10 10 10 5 -5 0 0 0 0 0 0 -5 -5 0 0 0 0 0 0 -5 " +
                "-5 0 0 0 0 0 0 -5 -5 0 0 0 0 0 0 -5 -5 0 0 0 0 0 0 -5 0 0 0 5 5 0 0 0",
            "-20 -10 -10 -5 -5 -10 -10 -20 -10 0 0 0 0 0 0 -10 -10 0 5 5 5 5 0 -10 -5 0 5 5 5 5 0 -5 " +
                "0 0 5 5 5 5 0 -5 -10 5 5 5 5 5 0 -10 -10 0 5 0 0 0 0 -10 -20 -10 -10 -5 -5 -10 -10 -20",
            "-30 -40 -40 -50 -50 -40 -40 -30 -30 -40 -40 -50 -50 -40 -40 -30 -30 -40 -40 -50 -50 -40 -40 -30 " +
                "-30 -40 -40 -50 -50 -40 -40 -30 -20 -30 -30 -40 -40 -30 -30 -20 -10 -20 -20 -20 -20 -20 -20 -10 " +
                "20 20 0 0 0 0 20 20 20 30 10 0 0 10 30 20",
            "-50 -40 -30 -20 -20 -30 -40 -50 -30 -20 -10 0 0 -10 -20 -30 -30 -10 20 30 30 20 -10 -30 " +
                "-30 -10 30 40 40 30 -10 -30 -30 -10 30 40 40 30 -10 -30 -30 -10 20 30 30 20 -10 -30 " +
                "-30 -30 0 0 0 0 -30 -30 -50 -30 -30 -30 -30 -30 -30 -50"
        ).map { text -> text.split(' ').mapNotNull { it.toIntOrNull() }.toIntArray() }
    }
}
