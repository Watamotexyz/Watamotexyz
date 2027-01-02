package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.sign

/**
 * Squares are numbered from a1 (0) to h1 (7), then a2 (8) up to h8 (63). Pieces are positive for
 * white and negative for black, 0 for none. A move is a single number, see [move].
 */
object Chess {
    const val PAWN = 1
    const val KNIGHT = 2
    const val BISHOP = 3
    const val ROOK = 4
    const val QUEEN = 5
    const val KING = 6

    const val WHITE = 1
    const val BLACK = -1

    const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    fun square(file: Int, rank: Int) = rank * 8 + file
    fun file(square: Int) = square and 7
    fun rank(square: Int) = square shr 3
    fun isLight(square: Int) = (file(square) + rank(square)) % 2 != 0

    /** @param promotion what the pawn becomes, or 0 */
    fun move(from: Int, to: Int, promotion: Int = 0) = from or (to shl 6) or (promotion shl 12)
    fun from(move: Int) = move and 63
    fun to(move: Int) = move shr 6 and 63
    fun promotion(move: Int) = move shr 12

    fun name(square: Int) = "${'a' + file(square)}${rank(square) + 1}"

    /** "e2e4", "e7e8q" */
    fun text(move: Int) = name(from(move)) + name(to(move)) + if (promotion(move) != 0) LETTERS[promotion(move)] else ""

    /** The opposite of [text], or null. */
    fun parse(text: String): Int? {
        if (text.length !in 4..5) return null
        fun square(at: Int) = (text[at] - 'a').takeIf { it in 0..7 }?.let { f -> (text[at + 1] - '1').takeIf { it in 0..7 }?.let { square(f, it) } }
        val promotion = if (text.length == 5) LETTERS.indexOf(text[4]).takeIf { it in KNIGHT..QUEEN } ?: return null else 0
        return move(square(0) ?: return null, square(2) ?: return null, promotion)
    }

    /** Worth of each kind of piece, in pawns. */
    val WORTH = intArrayOf(0, 1, 3, 3, 5, 9, 0)

    internal const val LETTERS = " pnbrqk"

    /** The squares that can be reached from each one in each direction: four straight ones, then four diagonals. */
    internal val RAYS = Array(64) { from ->
        Array(8) { d ->
            val (x, y) = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, -1 to 1, 1 to -1, -1 to -1)[d]
            (1..7).map { file(from) + x * it to rank(from) + y * it }.filter { it.first in 0..7 && it.second in 0..7 }
                .map { square(it.first, it.second) }.toIntArray()
        }
    }
    internal val KNIGHTS = near { x, y -> x * x + y * y == 5 }
    internal val KINGS = near { x, y -> x * x + y * y in 1..2 }

    private fun near(isOne: (Int, Int) -> Boolean) = Array(64) { from ->
        (0 until 64).filter { isOne(file(it) - file(from), rank(it) - rank(from)) }.toIntArray()
    }

    private var seed = 20240229L
    private fun next(): Long {
        seed += -0x61c8864680b583ebL
        var z = seed
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    internal val PIECE_KEYS = Array(13) { LongArray(64) { next() } }
    internal val CASTLING_KEYS = LongArray(16) { next() }
    internal val EN_PASSANT_KEYS = LongArray(64) { next() }
    internal val SIDE_KEY = next()
}

/** A game of chess at some moment, and how it came there. */
class ChessBoard private constructor(
    private val squares: IntArray,
    side: Int, castling: Int,
    /** The square that a pawn just jumped over, if another one can take it there; or -1. */
    enPassant: Int,
    /** Half moves since the last capture or pawn move. */
    quiet: Int,
    private val firstNumber: Int
) {
    /** [Chess.WHITE] or [Chess.BLACK]: whose turn it is. */
    var side = side
        private set
    /** White's right to castle on the king's side (1) and the queen's (2), then black's (4 and 8). */
    var castling = castling
        private set
    var enPassant = enPassant
        private set
    var quiet = quiet
        private set
    /** The same for two positions that are the same by the rules. */
    var key = 0L
        private set

    private val kings = IntArray(2)
    /** What [undo] needs. */
    private var past = Array(64) { Past() }
    /** Half moves played on this board. */
    var played = 0
        private set

    private class Past {
        var move = 0
        var taken = 0
        var castling = 0
        var enPassant = 0
        var quiet = 0
        var key = 0L
    }

    init {
        for (s in 0 until 64) {
            val piece = squares[s]
            if (abs(piece) == Chess.KING) kings[if (piece > 0) 0 else 1] = s
            if (piece != 0) key = key xor Chess.PIECE_KEYS[piece + 6][s]
        }
        key = key xor Chess.CASTLING_KEYS[castling]
        if (enPassant >= 0) key = key xor Chess.EN_PASSANT_KEYS[enPassant]
        if (side == Chess.BLACK) key = key xor Chess.SIDE_KEY
    }

    /** The position that this board was made from, as [fen] writes it. */
    val origin = fen()

    operator fun get(square: Int) = squares[square]

    fun pieces() = squares.copyOf()

    fun king(side: Int) = kings[if (side > 0) 0 else 1]

    /** The same position, without what was played before. */
    fun copy() = ChessBoard(squares.copyOf(), side, castling, enPassant, quiet, number)

    /** The same with what was played before, for another thread. */
    fun replayed() = parse(origin)!!.also { b -> moves().forEach(b::play) }

    private val number: Int get() {
        val blackStarted = (side == Chess.BLACK) == (played % 2 == 0)
        return firstNumber + (played + if (blackStarted) 1 else 0) / 2
    }

    fun isAttacked(square: Int, by: Int): Boolean {
        for (s in Chess.KNIGHTS[square]) if (squares[s] == by * Chess.KNIGHT) return true
        for (s in Chess.KINGS[square]) if (squares[s] == by * Chess.KING) return true
        val rank = Chess.rank(square) - by
        if (rank in 0..7) {
            val file = Chess.file(square)
            if (file > 0 && squares[rank * 8 + file - 1] == by * Chess.PAWN) return true
            if (file < 7 && squares[rank * 8 + file + 1] == by * Chess.PAWN) return true
        }
        val rays = Chess.RAYS[square]
        for (d in 0 until 8) for (s in rays[d]) {
            val piece = squares[s] * by
            if (piece == 0) continue
            if (piece == Chess.QUEEN || piece == if (d < 4) Chess.ROOK else Chess.BISHOP) return true
            break
        }
        return false
    }

    /** Is the player to move in check? */
    val isCheck get() = isAttacked(king(side), -side)

    /**
     * Writes the moves of the player to move, and those that leave the king in check too.
     * @param onlyTaking only captures and promotions to a queen
     * @return how many
     */
    internal fun candidates(moves: IntArray, onlyTaking: Boolean = false): Int {
        var n = 0
        for (from in 0 until 64) {
            val piece = squares[from] * side
            if (piece <= 0) continue
            when (piece) {
                Chess.PAWN -> n = pawnMoves(from, moves, n, onlyTaking)
                Chess.KNIGHT, Chess.KING -> {
                    for (to in (if (piece == Chess.KNIGHT) Chess.KNIGHTS else Chess.KINGS)[from]) {
                        val there = squares[to] * side
                        if (there < 0 || there == 0 && !onlyTaking) moves[n++] = Chess.move(from, to)
                    }
                    if (piece == Chess.KING && !onlyTaking) n = castles(from, moves, n)
                }
                else -> {
                    val rays = Chess.RAYS[from]
                    for (d in (if (piece == Chess.BISHOP) 4 else 0) until if (piece == Chess.ROOK) 4 else 8) for (to in rays[d]) {
                        val there = squares[to] * side
                        if (there < 0 || there == 0 && !onlyTaking) moves[n++] = Chess.move(from, to)
                        if (there != 0) break
                    }
                }
            }
        }
        return n
    }

    private fun pawnMoves(from: Int, moves: IntArray, start: Int, onlyTaking: Boolean): Int {
        var n = start
        val ahead = from + 8 * side
        val file = Chess.file(from)
        val isLast = Chess.rank(ahead) == if (side > 0) 7 else 0
        fun add(to: Int) {
            if (!isLast) moves[n++] = Chess.move(from, to)
            else for (p in Chess.QUEEN downTo if (onlyTaking) Chess.QUEEN else Chess.KNIGHT) moves[n++] = Chess.move(from, to, p)
        }
        if (squares[ahead] == 0 && (!onlyTaking || isLast)) {
            add(ahead)
            if (Chess.rank(from) == (if (side > 0) 1 else 6) && squares[ahead + 8 * side] == 0) moves[n++] = Chess.move(from, ahead + 8 * side)
        }
        if (file > 0 && (squares[ahead - 1] * side < 0 || ahead - 1 == enPassant)) add(ahead - 1)
        if (file < 7 && (squares[ahead + 1] * side < 0 || ahead + 1 == enPassant)) add(ahead + 1)
        return n
    }

    private fun castles(king: Int, moves: IntArray, start: Int): Int {
        var n = start
        val rights = if (side > 0) castling and 3 else castling shr 2
        if (rights == 0 || isAttacked(king, -side)) return n
        if (rights and 1 != 0 && squares[king + 1] == 0 && squares[king + 2] == 0 && !isAttacked(king + 1, -side)) moves[n++] = Chess.move(king, king + 2)
        if (rights and 2 != 0 && squares[king - 1] == 0 && squares[king - 2] == 0 && squares[king - 3] == 0 && !isAttacked(king - 1, -side)) {
            moves[n++] = Chess.move(king, king - 2)
        }
        return n
    }

    fun legalMoves(): List<Int> {
        val moves = IntArray(MOST_MOVES)
        val n = candidates(moves)
        return (0 until n).map { moves[it] }.filter { isSound(it) }
    }

    /** The same, only for the pieces on some squares: one bit for each. */
    internal fun legalMoves(from: Long): List<Int> {
        val moves = IntArray(MOST_MOVES)
        val n = candidates(moves)
        return (0 until n).map { moves[it] }.filter { from ushr Chess.from(it) and 1L != 0L && isSound(it) }
    }

    fun isLegal(move: Int) = move in legalMoves()

    /** Whether the king of the player to move is safe after this move. */
    private fun isSound(move: Int): Boolean {
        play(move)
        return !isAttacked(king(-side), side).also { undo() }
    }

    /** What the move takes: also a pawn beside it, "en passant". */
    fun taken(move: Int): Int {
        val to = Chess.to(move)
        return if (to == enPassant && abs(squares[Chess.from(move)]) == Chess.PAWN) -side * Chess.PAWN else squares[to]
    }

    fun isCastling(move: Int) = abs(squares[Chess.from(move)]) == Chess.KING && abs(Chess.to(move) - Chess.from(move)) == 2

    private fun set(square: Int, piece: Int) {
        val old = squares[square]
        if (old != 0) key = key xor Chess.PIECE_KEYS[old + 6][square]
        if (piece != 0) key = key xor Chess.PIECE_KEYS[piece + 6][square]
        squares[square] = piece
    }

    private fun remember(move: Int, taken: Int) {
        if (played == past.size) past = Array(past.size * 2) { if (it < played) past[it] else Past() }
        val p = past[played++]
        p.move = move
        p.taken = taken
        p.castling = castling
        p.enPassant = enPassant
        p.quiet = quiet
        p.key = key
    }

    /** Plays one of [legalMoves]. */
    fun play(move: Int) {
        val from = Chess.from(move)
        val to = Chess.to(move)
        val piece = squares[from]
        val kind = abs(piece)
        val jumped = enPassant
        remember(move, squares[to])
        key = key xor Chess.CASTLING_KEYS[castling]
        if (jumped >= 0) key = key xor Chess.EN_PASSANT_KEYS[jumped]
        quiet = if (kind == Chess.PAWN || squares[to] != 0) 0 else quiet + 1
        enPassant = -1

        set(from, 0)
        set(to, if (Chess.promotion(move) != 0) side * Chess.promotion(move) else piece)
        if (kind == Chess.PAWN) {
            if (to == jumped) set(to - 8 * side, 0)
            else if (abs(to - from) == 16) {
                val file = Chess.file(to)
                if (file > 0 && squares[to - 1] == -piece || file < 7 && squares[to + 1] == -piece) enPassant = (from + to) / 2
            }
        } else if (kind == Chess.KING) {
            kings[if (side > 0) 0 else 1] = to
            if (abs(to - from) == 2) {
                val rook = if (to > from) from + 3 else from - 4
                set((from + to) / 2, squares[rook])
                set(rook, 0)
            }
        }
        castling = castling and KEPT[from] and KEPT[to]
        side = -side
        key = key xor Chess.CASTLING_KEYS[castling] xor Chess.SIDE_KEY
        if (enPassant >= 0) key = key xor Chess.EN_PASSANT_KEYS[enPassant]
    }

    /** Takes back the last move. */
    fun undo() {
        val p = past[--played]
        side = -side
        if (p.move != PASS) {
            val from = Chess.from(p.move)
            val to = Chess.to(p.move)
            val piece = if (Chess.promotion(p.move) != 0) side * Chess.PAWN else squares[to]
            squares[from] = piece
            squares[to] = p.taken
            if (abs(piece) == Chess.PAWN && to == p.enPassant) squares[to - 8 * side] = -piece
            if (abs(piece) == Chess.KING) {
                kings[if (side > 0) 0 else 1] = from
                if (abs(to - from) == 2) {
                    val rook = if (to > from) from + 3 else from - 4
                    squares[rook] = squares[(from + to) / 2]
                    squares[(from + to) / 2] = 0
                }
            }
        }
        castling = p.castling
        enPassant = p.enPassant
        quiet = p.quiet
        key = p.key
    }

    /** Lets the other one play twice: only to think. */
    internal fun pass() {
        remember(PASS, 0)
        if (enPassant >= 0) key = key xor Chess.EN_PASSANT_KEYS[enPassant]
        enPassant = -1
        quiet++
        side = -side
        key = key xor Chess.SIDE_KEY
    }

    /** How many times this position was there already. */
    fun repetitions(): Int {
        var count = 0
        for (i in played - 2 downTo maxOf(0, played - quiet) step 2) if (past[i].key == key) count++
        return count
    }

    /** Nobody can win with what is left. */
    fun isDead(): Boolean {
        var small = 0
        for (piece in squares) when (abs(piece)) {
            0, Chess.KING -> Unit
            Chess.KNIGHT, Chess.BISHOP -> small++
            else -> return false
        }
        return small < 2
    }

    /** The moves played on this board so far. */
    fun moves() = (0 until played).map { past[it].move }

    /** The position in the usual notation. */
    fun fen(): String {
        val out = StringBuilder()
        for (rank in 7 downTo 0) {
            var empty = 0
            for (file in 0..7) {
                val piece = squares[Chess.square(file, rank)]
                if (piece == 0) {
                    empty++
                    continue
                }
                if (empty > 0) out.append(empty)
                empty = 0
                val letter = Chess.LETTERS[abs(piece)]
                out.append(if (piece > 0) letter.uppercaseChar() else letter)
            }
            if (empty > 0) out.append(empty)
            if (rank > 0) out.append('/')
        }
        out.append(if (side > 0) " w " else " b ")
        if (castling == 0) out.append('-') else for (i in 0..3) if (castling shr i and 1 != 0) out.append("KQkq"[i])
        out.append(' ').append(if (enPassant >= 0) Chess.name(enPassant) else "-")
        return out.append(' ').append(quiet).append(' ').append(number).toString()
    }

    override fun toString() = fen()

    companion object {
        /** More than there can be in any position. */
        internal const val MOST_MOVES = 256
        private const val PASS = -1

        /** What remains of the rights to castle once something moved from or to each square. */
        private val KEPT = IntArray(64) { 15 }.also {
            it[0] = 15 - 2
            it[4] = 15 - 3
            it[7] = 15 - 1
            it[56] = 15 - 8
            it[60] = 15 - 12
            it[63] = 15 - 4
        }

        /**
         * @param castling the rights that are still possible: those that the position does not allow are left out
         * @param enPassant as in [ChessBoard.enPassant], if that makes sense there
         * @return null if this cannot be a position
         */
        fun of(squares: IntArray, side: Int, castling: Int = 15, enPassant: Int = -1, quiet: Int = 0, number: Int = 1): ChessBoard? {
            if (squares.count { it == Chess.KING } != 1 || squares.count { it == -Chess.KING } != 1) return null
            if ((0..7).any { abs(squares[it]) == Chess.PAWN || abs(squares[56 + it]) == Chess.PAWN }) return null
            if (listOf(Chess.WHITE, Chess.BLACK).any { s -> squares.count { it.sign == s } > 16 || squares.count { it == s } > 8 }) return null
            var rights = castling
            fun need(square: Int, piece: Int, right: Int) {
                if (squares[square] != piece) rights = rights and right.inv()
            }
            need(4, Chess.KING, 3)
            need(0, Chess.ROOK, 2)
            need(7, Chess.ROOK, 1)
            need(60, -Chess.KING, 12)
            need(56, -Chess.ROOK, 8)
            need(63, -Chess.ROOK, 4)
            val jumped = enPassant.takeIf {
                it >= 0 && Chess.rank(it) == (if (side > 0) 5 else 2) && squares[it] == 0 && squares[it + 8 * side] == 0 &&
                    squares[it - 8 * side] == -side * Chess.PAWN &&
                    (Chess.file(it) > 0 && squares[it - 8 * side - 1] == side * Chess.PAWN || Chess.file(it) < 7 && squares[it - 8 * side + 1] == side * Chess.PAWN)
            } ?: -1
            val board = ChessBoard(squares.copyOf(), side, rights, jumped, quiet, number)
            // The one who just played cannot have left the king in check.
            return board.takeIf { !it.isAttacked(it.king(-side), side) }
        }

        fun start() = parse(Chess.START)!!

        fun parse(fen: String): ChessBoard? {
            val parts = fen.trim().split(' ')
            val squares = IntArray(64)
            var file = 0
            var rank = 7
            for (c in parts[0]) when {
                c == '/' -> {
                    rank--
                    file = 0
                }
                c.isDigit() -> file += c - '0'
                else -> {
                    val kind = Chess.LETTERS.indexOf(c.lowercaseChar())
                    if (kind < 1 || file > 7 || rank < 0) return null
                    squares[Chess.square(file++, rank)] = if (c.isUpperCase()) kind else -kind
                }
            }
            val jumped = parts.getOrNull(3)?.takeIf { it.length == 2 }?.let { Chess.square(it[0] - 'a', it[1] - '1') } ?: -1
            return of(
                squares, if (parts.getOrNull(1) == "b") Chess.BLACK else Chess.WHITE,
                parts.getOrNull(2).orEmpty().sumOf { c -> "KQkq".indexOf(c).let { if (it < 0) 0 else 1 shl it } }, jumped,
                parts.getOrNull(4)?.toIntOrNull() ?: 0, parts.getOrNull(5)?.toIntOrNull() ?: 1
            )
        }
    }
}
