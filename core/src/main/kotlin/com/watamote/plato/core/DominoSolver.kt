package com.watamote.plato.core

import java.util.stream.IntStream
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** The 28 tiles, by number. A hand is a mask of these numbers. */
object Domino {
    const val TILES = 28
    const val ALL = (1 shl TILES) - 1
    /** That many for each player at the start. */
    const val HAND = 7

    private val lows = IntArray(TILES)
    private val highs = IntArray(TILES)
    private val numbers = Array(7) { IntArray(7) }
    /** The tiles that have each value. */
    internal val suits = IntArray(7)
    /** The pips of the first half of the tiles, then of the second one, for each mask of 14 tiles. */
    private val sums = Array(2) { ShortArray(1 shl 14) }

    init {
        var n = 0
        for (a in 0..6) for (b in a..6) {
            lows[n] = a
            highs[n] = b
            numbers[a][b] = n
            numbers[b][a] = n
            suits[a] = suits[a] or (1 shl n)
            suits[b] = suits[b] or (1 shl n)
            n++
        }
        for (half in 0..1) for (mask in 1 until (1 shl 14)) {
            val first = Integer.numberOfTrailingZeros(mask)
            sums[half][mask] = (sums[half][mask and (mask - 1)] + pips(half * 14 + first)).toShort()
        }
    }

    fun tile(a: Int, b: Int) = numbers[a][b]
    fun low(tile: Int) = lows[tile]
    fun high(tile: Int) = highs[tile]
    fun isDouble(tile: Int) = lows[tile] == highs[tile]
    fun pips(tile: Int) = lows[tile] + highs[tile]
    /** Of a whole hand. */
    fun sum(hand: Int): Int = sums[0][hand and 0x3fff] + sums[1][hand ushr 14]
    fun other(tile: Int, value: Int) = lows[tile] + highs[tile] - value
    fun name(tile: Int) = "${lows[tile]}-${highs[tile]}"
    fun tiles(hand: Int) = (0 until TILES).filter { hand shr it and 1 != 0 }
}

/**
 * What can be played on. Ends 0 and 1 are those of the line. Ends 2 and 3 are the other sides of the
 * first double, the spinner, that "all fives" opens once both sides of it in the line are taken.
 *
 * Three bits for the value of each end, 7 for none; four to tell that a double is there; three for the
 * spinner, and two to tell that it is itself the end 0 or 1.
 */
@JvmInline
value class DominoChain(val bits: Int) {
    val isEmpty get() = bits and 7 == NONE
    val spinner get() = bits shr 16 and 7
    /** Whether the spinner can be played on above and below the line. */
    private val isOpen get() = spinner != NONE && bits shr 19 and 3 == 0

    /** What a tile must have to go there, or [NONE]. */
    fun at(end: Int, fives: Boolean): Int {
        val value = bits shr 3 * end and 7
        return if (end < 2) value else if (!fives || !isOpen) NONE else if (value == NONE) spinner else value
    }

    fun isDouble(end: Int) = bits shr 12 + end and 1 != 0

    /** The sum of the ends, for "all fives". */
    val sum: Int
        get() {
            if (isEmpty) return 0
            if (bits shr 19 and 3 == 3) return 2 * spinner
            var sum = 0
            for (end in 0..3) {
                val value = bits shr 3 * end and 7
                if (value != NONE) sum += if (isDouble(end)) 2 * value else value
            }
            return sum
        }

    /** Every tile that goes somewhere. */
    fun playable(fives: Boolean): Int {
        if (isEmpty) return Domino.ALL
        var tiles = Domino.suits[bits and 7] or Domino.suits[bits shr 3 and 7]
        if (fives && isOpen) for (end in 2..3) tiles = tiles or Domino.suits[at(end, true)]
        return tiles
    }

    /** @param end anything for the first tile */
    fun play(tile: Int, end: Int): DominoChain {
        val double = Domino.isDouble(tile)
        if (isEmpty) {
            val ends = Domino.low(tile) or (Domino.high(tile) shl 3) or (0b111111 shl 6)
            return DominoChain(ends or if (double) (3 shl 12) or (Domino.low(tile) shl 16) or (3 shl 19) else NONE shl 16)
        }
        val value = Domino.other(tile, at(end, true))
        var next = bits and (7 shl 3 * end).inv() and (1 shl 12 + end).inv() or (value shl 3 * end)
        if (end < 2) next = next and (1 shl 19 + end).inv()
        if (double) {
            next = next or (1 shl 12 + end)
            if (spinner == NONE) next = next and (7 shl 16).inv() or (value shl 16) or (1 shl 19 + end)
        }
        return DominoChain(next)
    }

    /** The same one for two lines that only differ by which end comes first. */
    internal val normal: DominoChain
        get() {
            fun part(end: Int) = (bits shr 3 * end and 7) or (bits shr 12 + end and 1 shl 3) or (if (end < 2) bits shr 19 + end and 1 shl 4 else 0)
            fun pair(end: Int) = minOf(part(end), part(end + 1)) * 32 + maxOf(part(end), part(end + 1))
            return DominoChain(pair(0) * 8192 + pair(2) * 8 + spinner)
        }

    companion object {
        const val NONE = 7
        val EMPTY = DominoChain(0b111111111111 or (NONE shl 16))

        /** @param spinner the number of the first double that was played, as far as we know */
        fun of(line: DominoLine, spinner: Int?): DominoChain {
            if (line.tiles.isEmpty()) return EMPTY
            var bits = (spinner?.let(Domino::low) ?: NONE) shl 16
            for (i in 0..3) {
                val end = line.ends[i]
                // A side of the spinner where nothing was played yet.
                if (end == null || i >= 2 && end.isDouble && end.value == spinner?.let(Domino::low)) {
                    bits = bits or (NONE shl 3 * i)
                    continue
                }
                bits = bits or (end.value shl 3 * i)
                if (end.isDouble) bits = bits or (1 shl 12 + i)
                if (i < 2 && end.isDouble && spinner == Domino.tile(end.value, end.value)) bits = bits or (1 shl 19 + i)
            }
            return DominoChain(bits)
        }
    }
}

/** At least [count] tiles of the other player have none of these [values]. */
class DominoLack(val values: Set<Int>, val count: Int) {
    internal val allowed = Domino.ALL and values.fold(0) { mask, v -> mask or Domino.suits[v] }.inv()
}

/** The ways to play of Plato. Nothing can be drawn in [BLOCK]. */
enum class DominoMode { DRAW, BLOCK, FIVES }

/** A round in progress, when it is my turn. */
class DominoState(
    val hand: Int,
    /** The tiles that were played. */
    val played: Int,
    val chain: DominoChain,
    /** How many tiles the other player has. */
    val theirs: Int,
    /** How many can still be drawn. Those that are neither here nor in a hand are out of the game. */
    val boneyard: Int,
    /** What each of us has, and what it takes to win. */
    val score: Int = 0,
    val theirScore: Int = 0,
    val goal: Int = 50,
    val isFives: Boolean = false,
    /** What the other player does not have, the oldest first: with fewer tiles, as those drawn since are not known. */
    val lacks: List<DominoLack> = emptyList()
) {
    /** What the other player can have. */
    val unseen get() = Domino.ALL and hand.inv() and played.inv()

    val mode
        get() = when {
            isFives -> DominoMode.FIVES
            boneyard == 0 && Integer.bitCount(unseen) > theirs -> DominoMode.BLOCK
            else -> DominoMode.DRAW
        }
}

/** @param end see [DominoChain]
 * @param chance to win the whole game after that, from 0 to 1 */
class DominoChoice(val tile: Int, val end: Int, val chance: Float) {
    override fun toString() = "${Domino.name(tile)} at $end: %.3f".format(chance)
}

class DominoAdvice(
    /** The best one first. */
    val choices: List<DominoChoice>,
    /** Every tile is known and every move was worked out to the end. */
    val isSure: Boolean
) {
    val best get() = choices[0]
}

/** How likely it is to win from some scores. */
internal class DominoMatch(private val goal: Int, private val mode: DominoMode) {
    private val table = FloatArray((goal + 1) * (goal + 1))

    init {
        // In "all fives", both players score little by little: it only depends on what is left to do.
        if (mode == DominoMode.FIVES) for (a in 1..goal) for (b in 1..goal) {
            table[a * (goal + 1) + b] = (1 / (1 + exp(-FIVES_SLOPE * (b - a) / sqrt((a + b).toDouble())))).toFloat()
        } else for (a in 1..goal) for (b in 1..goal) {
            // Otherwise one of them wins the points of each round.
            var chance = 0f
            for ((points, share) in if (mode == DominoMode.DRAW) DRAWS else BLOCKS) chance += share / 2 * ((if (points >= a) 1f else left(a - points, b)) + (if (points >= b) 0f else left(a, b - points)))
            table[a * (goal + 1) + b] = chance
        }
    }

    private fun left(a: Int, b: Int) = table[a * (goal + 1) + b]

    fun chance(mine: Int, theirs: Int) = when {
        mine >= goal && theirs >= goal -> if (mine == theirs) 0.5f else if (mine > theirs) 1f else 0f
        mine >= goal -> 1f
        theirs >= goal -> 0f
        else -> left(goal - mine, goal - theirs)
    }

    private companion object {
        const val FIVES_SLOPE = 0.35
        /** How many points a round gives, and how often: measured on games played by this program. */
        val DRAWS = listOf(
            2 to 0.16f, 7 to 0.18f, 12 to 0.15f, 17 to 0.11f, 22 to 0.09f, 27 to 0.07f, 32 to 0.05f, 37 to 0.04f, 42 to 0.035f, 50 to 0.05f, 65 to 0.065f
        )
        val BLOCKS = listOf(2 to 0.19f, 7 to 0.33f, 12 to 0.24f, 17 to 0.13f, 22 to 0.06f, 28 to 0.05f)
    }
}

/** One round, where every tile is somewhere. Player 0 is me. */
internal class DominoRound(val isFives: Boolean, private val goal: Int) {
    val hands = IntArray(2)
    val scores = IntArray(2)
    /** The tiles of the line. */
    var played = 0
    var chain = DominoChain.EMPTY
    var turn = 0
    var isOver = false
    /** In the order in which they will be drawn, from [stockAt] until [stockEnd]. */
    val stock = IntArray(Domino.TILES)
    var stockAt = 0
    var stockEnd = 0

    fun copyFrom(o: DominoRound) {
        hands[0] = o.hands[0]
        hands[1] = o.hands[1]
        scores[0] = o.scores[0]
        scores[1] = o.scores[1]
        played = o.played
        chain = o.chain
        turn = o.turn
        isOver = o.isOver
        o.stock.copyInto(stock, o.stockAt, o.stockAt, o.stockEnd)
        stockAt = o.stockAt
        stockEnd = o.stockEnd
    }

    /** Writes what the player whose turn it is can do, as tile * 4 + end, and returns how many things that is. */
    fun moves(out: IntArray): Int {
        var n = 0
        var left = hands[turn] and chain.playable(isFives)
        val isEmpty = chain.isEmpty
        val e0 = chain.at(0, isFives)
        // Two ends that are alike give the same game.
        val e1 = chain.at(1, isFives).let { if (it == e0 && (!isFives || chain.isDouble(0) == chain.isDouble(1) && chain.spinner == DominoChain.NONE)) DominoChain.NONE else it }
        val e2 = chain.at(2, isFives)
        val e3 = chain.at(3, isFives).let { if (it == e2 && chain.isDouble(2) == chain.isDouble(3)) DominoChain.NONE else it }
        while (left != 0) {
            val tile = Integer.numberOfTrailingZeros(left)
            left = left and (left - 1)
            val a = Domino.low(tile)
            val b = Domino.high(tile)
            if (isEmpty) out[n++] = tile * 4 else {
                if (e0 == a || e0 == b) out[n++] = tile * 4
                if (e1 == a || e1 == b) out[n++] = tile * 4 + 1
                if (e2 != DominoChain.NONE) {
                    if (e2 == a || e2 == b) out[n++] = tile * 4 + 2
                    if (e3 == a || e3 == b) out[n++] = tile * 4 + 3
                }
            }
        }
        return n
    }

    fun play(move: Int) {
        val tile = move shr 2
        chain = chain.play(tile, move and 3)
        played = played or (1 shl tile)
        hands[turn] = hands[turn] and (1 shl tile).inv()
        if (isFives) {
            val sum = chain.sum
            if (sum % 5 == 0) scores[turn] += sum
            if (scores[turn] >= goal) isOver = true
        }
        if (hands[turn] == 0) {
            isOver = true
            if (!isFives) scores[turn] += Domino.sum(hands[1 - turn])
        }
        turn = 1 - turn
        if (!isOver) settle()
    }

    /** Draws and passes, until there is something to play. */
    private fun settle() {
        val playable = chain.playable(isFives)
        if (hands[turn] and playable != 0) return
        while (stockAt < stockEnd) {
            val tile = 1 shl stock[stockAt++]
            hands[turn] = hands[turn] or tile
            if (tile and playable != 0) return
        }
        turn = 1 - turn
        if (hands[turn] and playable != 0) return
        isOver = true
        if (isFives) return
        val a = Domino.sum(hands[0])
        val b = Domino.sum(hands[1])
        if (a < b) scores[0] += b else if (b < a) scores[1] += a
    }
}

/**
 * How a reasonable player chooses, knowing only their own tiles and the line: used to imagine how a
 * round goes on.
 */
internal class DominoHabits(
    private val pips: Float, private val double: Float,
    /** For each of my tiles that goes at the new ends, and each one that the other player may have. */
    private val own: Float, private val unseen: Float,
    /** In "all fives", for the points that I get, and those that I help to get. */
    private val points: Float = 0f, private val given: Float = 0f
) {
    fun worth(r: DominoRound, move: Int): Float {
        val tile = move shr 2
        val hand = r.hands[r.turn] and (1 shl tile).inv()
        val next = r.chain.play(tile, move and 3)
        val playable = next.playable(r.isFives)
        // What the other player may have: everything but my tiles and the line.
        val hidden = Domino.ALL and (hand or r.played or (1 shl tile)).inv()
        var worth = pips * Domino.pips(tile) + own * Integer.bitCount(hand and playable) - unseen * Integer.bitCount(hidden and playable)
        if (Domino.isDouble(tile)) worth += double
        if (r.isFives) {
            val sum = next.sum
            if (sum % 5 == 0) worth += points * sum
            worth -= given * sum
        }
        return worth
    }

    /** The best of [n] moves, or sometimes another one. */
    fun choose(r: DominoRound, moves: IntArray, n: Int, random: Luck): Int {
        if (n == 1) return moves[0]
        var best = 0
        var most = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            // As many as their weights say, without adding them up.
            val worth = worth(r, moves[i]) - if (random.isOff) 0f else NOISE * ln(-ln(random.share()))
            if (worth > most) {
                most = worth
                best = moves[i]
            }
        }
        return best
    }

    companion object {
        private const val NOISE = 0.6f

        /** What wins most often in games between such players. */
        private val all = mapOf(
            DominoMode.DRAW to DominoHabits(0.22f, 1.7f, 0.35f, 3.3f), DominoMode.BLOCK to DominoHabits(0.32f, 0.85f, 0.9f, 0.75f),
            DominoMode.FIVES to DominoHabits(0.14f, 0.62f, 0.51f, 0.19f, 0.69f, 0.18f)
        )

        fun of(mode: DominoMode) = all.getValue(mode)
    }
}

/** Fast random numbers, the same ones for the same [seed]; 0 for none at all. */
internal class Luck(seed: Long) {
    private var state = seed * -7046029254386353131L
    val isOff = seed == 0L

    private fun next(): Long {
        state += -7046029254386353131L
        var z = state
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return z xor (z ushr 31)
    }

    fun below(limit: Int) = ((next() ushr 33) % limit).toInt()

    /** Between 0 and 1, never one of them. */
    fun share() = ((next() ushr 40) + 0.5f) / (1 shl 24)
}

/** What the other player may hold, as far as we know. */
internal class DominoDealer(private val s: DominoState) {
    private val tiles = Domino.tiles(s.unseen).toIntArray()
    /** For each group of their tiles, how many there are and which ones are possible. */
    private val groups = ArrayList<Pair<Int, Int>>()

    init {
        var left = s.theirs
        var taken = 0
        for ((i, lack) in s.lacks.withIndex()) {
            val count = minOf(lack.count - taken, left)
            if (count <= 0) continue
            groups.add(count to s.lacks.drop(i).fold(Domino.ALL) { mask, l -> mask and l.allowed })
            left -= count
            taken += count
        }
        if (left > 0) groups.add(left to Domino.ALL)
    }

    /** Whether there is only one possibility. */
    val isSure get() = tiles.size == s.theirs

    fun deal(r: DominoRound, random: Luck) {
        var n = tiles.size
        var theirs = 0
        fun take(i: Int): Int = tiles[i].also {
            tiles[i] = tiles[--n]
            tiles[n] = it
        }
        for ((count, allowed) in groups) repeat(count) {
            if (n == 0) return@repeat
            // From some place on, the first tile that is possible; any of them when none is.
            val start = random.below(n)
            val found = (0 until n).firstOrNull { allowed shr tiles[(start + it) % n] and 1 != 0 } ?: 0
            theirs = theirs or (1 shl take((start + found) % n))
        }
        r.hands[0] = s.hand
        r.hands[1] = theirs
        r.scores[0] = s.score
        r.scores[1] = s.theirScore
        r.played = s.played
        r.chain = s.chain
        r.turn = 0
        r.isOver = false
        r.stockAt = 0
        r.stockEnd = minOf(s.boneyard, n)
        for (i in 0 until r.stockEnd) r.stock[i] = take(random.below(n))
    }
}

/**
 * Looks for the best move when some tiles are hidden: imagines again and again where they may be,
 * and how the round goes on, more and more often with the moves that turn out well.
 */
internal class DominoTree(private val s: DominoState, private val match: DominoMatch, private val habits: DominoHabits) {
    // Of each node. The first one is the position on the screen.
    private var move = IntArray(4096)
    private var child = IntArray(4096) { -1 }
    private var next = IntArray(4096) { -1 }
    private var visits = IntArray(4096)
    /** How many times it was possible. */
    private var chances = IntArray(4096)
    /** Of what the one who moves there gets. */
    private var sum = FloatArray(4096)
    private var size = 1
    private var lowest = 1f
    private var highest = 0f

    private fun add(parent: Int, code: Int): Int {
        if (size == move.size) {
            val more = 2 * size
            move = move.copyOf(more)
            child = child.copyOf(more)
            next = next.copyOf(more)
            visits = visits.copyOf(more)
            chances = chances.copyOf(more)
            sum = sum.copyOf(more)
        }
        move[size] = code
        child[size] = -1
        next[size] = child[parent]
        child[parent] = size
        return size++
    }

    fun run(seed: Long, budget: Budget, most: Int) {
        val random = Luck(seed)
        val dealer = DominoDealer(s)
        val r = DominoRound(s.isFives, s.goal)
        val moves = IntArray(4 * Domino.TILES)
        val nodes = IntArray(4 * Domino.TILES)
        val path = IntArray(64)
        val movers = IntArray(64)
        for (turn in 0 until most) {
            if (turn and 15 == 0 && budget.isOver) return
            dealer.deal(r, random)
            // Once the known part is left, both play by their habits. The other player always does.
            var at = 0
            var depth = 0
            while (!r.isOver) {
                val n = r.moves(moves)
                val mover = r.turn
                var chosen = -1
                if (at >= 0) {
                    for (i in 0 until n) {
                        var c = child[at]
                        while (c >= 0 && move[c] != moves[i]) c = next[c]
                        nodes[i] = c
                    }
                    if (mover == 1) {
                        val code = habits.choose(r, moves, n, random)
                        chosen = (0 until n).first { moves[it] == code }
                    } else {
                        val fresh = (0 until n).count { nodes[it] < 0 }
                        if (fresh > 0) {
                            var left = random.below(fresh)
                            chosen = (0 until n).first { nodes[it] < 0 && left-- == 0 }
                        } else {
                            var best = Float.NEGATIVE_INFINITY
                            val spread = maxOf(highest - lowest, 0.01f)
                            for (i in 0 until n) {
                                val c = nodes[i]
                                val value = (sum[c] / visits[c] - lowest) / spread
                                val score = value + CURIOSITY * sqrt(ln(chances[c].toFloat() + 1) / visits[c])
                                if (score > best) {
                                    best = score
                                    chosen = i
                                }
                            }
                        }
                    }
                    val isNew = nodes[chosen] < 0
                    if (isNew) nodes[chosen] = add(at, moves[chosen])
                    for (i in 0 until n) if (nodes[i] >= 0) chances[nodes[i]]++
                    path[depth] = nodes[chosen]
                    movers[depth++] = mover
                    at = if (isNew) -1 else nodes[chosen]
                    r.play(moves[chosen])
                } else r.play(habits.choose(r, moves, n, random))
            }
            val won = match.chance(r.scores[0], r.scores[1])
            lowest = minOf(lowest, won)
            highest = maxOf(highest, won)
            for (i in 0 until depth) {
                visits[path[i]]++
                sum[path[i]] += if (movers[i] == 0) won else 1 - won
            }
        }
    }

    /** Calls [each] with every move of the first position, how often it was tried, and the sum of what that gave. */
    fun results(each: (Int, Int, Float) -> Unit) {
        var c = child[0]
        while (c >= 0) {
            each(move[c], visits[c], sum[c])
            c = next[c]
        }
    }

    private companion object {
        const val CURIOSITY = 0.5f
    }
}

/** The end of a round where nothing is hidden any more: works out every move. */
internal class DominoEndgame(private val match: DominoMatch, private val isFives: Boolean, goal: Int, private val budget: Budget) {
    private val rounds = Array(64) { DominoRound(isFives, goal) }
    private val moves = Array(64) { IntArray(4 * Domino.TILES) }
    /** What is known of positions seen before: at least that much for the one who plays, and at most that much. */
    private val known = HashMap<Key, Bounds>()
    private var steps = 0

    /** Everything that matters for what follows. */
    private data class Key(val hands: Long, val chain: Int, val scores: Int)

    private class Bounds(var least: Float, var most: Float)

    private fun key(r: DominoRound): Key {
        val e0 = r.chain.at(0, false)
        val e1 = r.chain.at(1, false)
        return Key(
            r.hands[0].toLong() or (r.hands[1].toLong() shl 28) or (r.turn.toLong() shl 56),
            if (isFives) r.chain.bits else minOf(e0, e1) * 8 + maxOf(e0, e1), if (isFives) r.scores[0] * 1000 + r.scores[1] else 0
        )
    }

    /** What each move of [r] is worth for me, from 0 to 1: exactly for the best ones, and at most that for the others. */
    fun solve(r: DominoRound): List<DominoChoice> {
        val n = order(r, 0)
        var best = 0f
        return (0 until n).map { i ->
            val move = moves[0][i]
            val worth = after(r, move, 0, best - TIE, 1f)
            best = maxOf(best, worth)
            DominoChoice(move shr 2, move and 3, worth)
        }
    }

    /** First those that leave the least to play to the other one. */
    private fun order(r: DominoRound, depth: Int): Int {
        val list = moves[depth]
        val n = r.moves(list)
        for (i in 0 until n) {
            val move = list[i]
            val next = r.chain.play(move shr 2, move and 3)
            val points = if (isFives && next.sum % 5 == 0) next.sum else 0
            val answers = Integer.bitCount(r.hands[1 - r.turn] and next.playable(isFives))
            list[i] = ((16 * answers - 8 * points - Domino.pips(move shr 2) + 1000) shl 7) or move
        }
        list.sort(0, n)
        for (i in 0 until n) list[i] = list[i] and 127
        return n
    }

    private fun after(r: DominoRound, move: Int, depth: Int, least: Float, most: Float): Float {
        val next = rounds[depth + 1]
        next.copyFrom(r)
        next.play(move)
        if (next.isOver) return match.chance(next.scores[0], next.scores[1]).let { if (r.turn == 0) it else 1 - it }
        return if (next.turn == r.turn) value(next, depth + 1, least, most) else 1 - value(next, depth + 1, 1 - most, 1 - least)
    }

    /** For the one who plays: exact between [least] and [most], and otherwise on the right side of them. */
    private fun value(r: DominoRound, depth: Int, least: Float, most: Float): Float {
        val bounds = known.getOrPut(key(r)) { Bounds(0f, 1f) }
        if (bounds.least >= most || bounds.least == bounds.most) return bounds.least
        if (bounds.most <= least) return bounds.most
        if (++steps and 255 == 0) budget.check()
        val n = order(r, depth)
        var best = 0f
        for (i in 0 until n) {
            best = maxOf(best, after(r, moves[depth][i], depth, maxOf(least, best), most))
            if (best >= most) break
        }
        if (best < most) bounds.most = minOf(bounds.most, best)
        if (best > least) bounds.least = maxOf(bounds.least, best)
        return best
    }

    private companion object {
        const val TIE = 1e-4f
    }
}

/** Decides what to play in a round of dominoes. */
class DominoSolver(private val threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)) {
    /** @return null when there is nothing to play */
    fun advise(s: DominoState, budget: Budget, most: Int = 40_000): DominoAdvice? {
        val match = DominoMatch(s.goal, s.mode)
        val habits = DominoHabits.of(s.mode)
        val round = DominoRound(s.isFives, s.goal)
        val dealer = DominoDealer(s)
        dealer.deal(round, Luck(1))
        val moves = IntArray(4 * Domino.TILES)
        val n = round.moves(moves)
        if (n == 0) return null
        if (dealer.isSure && s.boneyard == 0) try {
            val choices = DominoEndgame(match, s.isFives, s.goal, budget.part(ENDGAME_MS)).solve(round)
            // Among equals, the one that looks best to somebody who does not see everything.
            val most = choices.maxOf { it.chance } - 1e-4f
            return DominoAdvice(choices.sortedWith(compareBy({ -minOf(it.chance, most) }, { -habits.worth(round, it.tile * 4 + it.end) })), isSure = true)
        } catch (e: OutOfTime) {
            // Too many possibilities yet: as if something was hidden.
        }
        if (n == 1) return DominoAdvice(listOf(DominoChoice(moves[0] shr 2, moves[0] and 3, match.chance(s.score, s.theirScore))), isSure = false)
        val visits = IntArray(4 * Domino.TILES)
        val sums = FloatArray(4 * Domino.TILES)
        fun work(i: Int) {
            val tree = DominoTree(s, match, habits)
            tree.run(i + 1L, budget, most)
            synchronized(visits) {
                tree.results { move, tried, sum ->
                    visits[move] += tried
                    sums[move] += sum
                }
            }
        }
        if (threads == 1) work(0) else IntStream.range(0, threads).parallel().forEach(::work)
        return DominoAdvice((0 until n).map { moves[it] }.sortedByDescending { visits[it] }.map {
            DominoChoice(it shr 2, it and 3, if (visits[it] == 0) 0f else sums[it] / visits[it])
        }, isSure = false)
    }

    private companion object {
        const val ENDGAME_MS = 350L
    }
}
