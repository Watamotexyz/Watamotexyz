package com.watamote.plato.core

import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * A board of dots and boxes. Its lines are numbered: first the horizontal ones, row by row from the
 * top, then the vertical ones.
 * @param columns boxes, not dots
 */
class BoxLayout(val columns: Int, val rows: Int) {
    val boxes = columns * rows
    private val horizontals = columns * (rows + 1)
    val lines = horizontals + (columns + 1) * rows

    /** The line above the box; [row] can be one too many, for the bottom of the board. */
    fun horizontal(column: Int, row: Int) = row * columns + column

    /** The line on the left of the box; [column] can be one too many, for the right of the board. */
    fun vertical(column: Int, row: Int) = horizontals + row * (columns + 1) + column

    fun isHorizontal(line: Int) = line < horizontals
    fun column(line: Int) = if (isHorizontal(line)) line % columns else (line - horizontals) % (columns + 1)
    fun row(line: Int) = if (isHorizontal(line)) line / columns else (line - horizontals) / (columns + 1)

    /** The four lines of each box. */
    val around = Array(boxes) {
        val c = it % columns
        val r = it / columns
        intArrayOf(horizontal(c, r), horizontal(c, r + 1), vertical(c, r), vertical(c + 1, r))
    }

    /** The box above a line, or on its left, then the one on the other side; -1 outside of the board. */
    internal val beside = Array(lines) { line ->
        val c = column(line)
        val r = row(line)
        val before = if (isHorizontal(line)) (if (r > 0) (r - 1) * columns + c else -1) else if (c > 0) r * columns + c - 1 else -1
        val after = if (isHorizontal(line)) (if (r < rows) r * columns + c else -1) else if (c < columns) r * columns + c else -1
        intArrayOf(before, after)
    }

    /** Each line alone. */
    internal val single = Array(lines) { intArrayOf(it) }

    /** The box on each side of a line, or -1 outside of the board; the first one is always there. */
    val sides = Array(lines) { line -> (0 until boxes).filter { line in around[it] }.let { intArrayOf(it[0], it.getOrElse(1) { -1 }) } }
}

enum class BoxMove {
    /** Closes at least a box. */
    TAKE,
    /** Leaves boxes that could be taken, so that the other player has to open the next ones. */
    LEAVE,
    /** Gives nothing. */
    SAFE,
    /** Opens boxes to the other player. */
    GIVE
}

/** Who wins if nobody makes a mistake; [UNKNOWN] while the game is too open to tell. */
enum class BoxOutlook { WIN, LOSS, UNKNOWN }

/**
 * @param boxes how many the line takes, leaves or gives
 * @param forced no line can be drawn without giving any
 */
class BoxAdvice(val line: Int, val move: BoxMove, val boxes: Int, val outlook: BoxOutlook, val forced: Boolean = false)

/**
 * Plays dots and boxes. It relies on what is known of the game: when boxes can be taken, take them
 * all, or leave exactly the last two (four in a ring) to make the other player open the next ones.
 *
 * What is worked out for a position helps for the next ones. Several threads can use it.
 */
class BoxSolver(val layout: BoxLayout) {
    private val memory = Memory()
    /** With more lines than that which give nothing, giving a box is nearly always a waste. */
    private val enoughSafe = layout.boxes / 3

    /**
     * @param drawn the lines already there, numbered like in [BoxLayout]
     * @param lead my boxes minus those of the other player so far
     * @param compareMs time to compare the lines with each other while the game is too open to work it out
     * @param isAlone uses only the thread that calls it
     */
    fun advise(drawn: BooleanArray, lead: Int, budget: Budget, compareMs: Long = 300, isAlone: Boolean = false): BoxAdvice? {
        val position = Position(layout, drawn)
        if (position.left == 0) return null
        val string = position.lastString() ?: return choose(position, lead, budget, compareMs, isAlone)
        // Whatever comes next, these boxes are to be taken.
        if (string.boxes > string.toLeave) return BoxAdvice(string.take, BoxMove.TAKE, string.closes, BoxOutlook.UNKNOWN)

        val boxes = position.takeAll()
        val take = BoxAdvice(string.take, BoxMove.TAKE, string.closes, BoxOutlook.UNKNOWN)
        if (position.left == 0) return take
        // The last ones: take them and play again, or leave them and let the other one play?
        val margin = try {
            Search(position, memory, budget).value(0).toFloat()
        } catch (e: OutOfTime) {
            // Too open: compare how often each choice wins.
            val again = Sampling(Position(layout, position.drawn()), lead + boxes, enoughSafe)
            again.run(compareMs / 2)
            val passed = Sampling(Position(layout, position.drawn()), boxes - lead, enoughSafe)
            passed.run(compareMs / 2)
            return if (again.chance() >= 1 - passed.chance()) take
            else BoxAdvice(string.leave, BoxMove.LEAVE, boxes, BoxOutlook.UNKNOWN)
        }
        val ifTaken = lead + boxes + margin
        val ifLeft = lead - boxes - margin
        val outlook = if (maxOf(ifTaken, ifLeft) > 0) BoxOutlook.WIN else BoxOutlook.LOSS
        return if (ifTaken >= ifLeft) BoxAdvice(string.take, BoxMove.TAKE, string.closes, outlook)
        else BoxAdvice(string.leave, BoxMove.LEAVE, boxes, outlook)
    }

    /** The best line when there is nothing to take. */
    private fun choose(position: Position, lead: Int, budget: Budget, compareMs: Long, isAlone: Boolean): BoxAdvice {
        val moves = Position.Moves(layout.lines)
        position.list(moves)
        fun advice(i: Int, outlook: BoxOutlook): BoxAdvice {
            val given = Position(layout, position.drawn()).give(moves.lines[i])
            val forced = (0 until moves.count).all { moves.sizes[it] > 0 }
            return BoxAdvice(moves.lines[i], if (given > 0) BoxMove.GIVE else BoxMove.SAFE, given, outlook, forced)
        }
        val solvable = isSolvable(position.free)
        var goal = maxOf(1 - lead, -position.left)
        if ((goal + position.left) % 2 != 0) goal++

        fun works(i: Int, goal: Int, part: Budget) = Search(Position(layout, position.drawn()), memory, part)
            .works(moves.lines[i], moves.sizes[i], moves.costs[i], goal)

        // Often it was worked out already, with the previous line.
        val known = if (solvable) Search(position, memory, budget).known(goal) else -1
        var best = (0 until moves.count).firstOrNull { moves.lines[it] == known } ?: -1
        try {
            if (best >= 0 && !works(best, goal, budget.part(compareMs))) best = -1
        } catch (e: OutOfTime) {
            best = -1
        }
        var candidates = if (best >= 0) listOf(best) + ((0 until moves.count) - best) else {
            val sampling = Sampling(Position(layout, position.drawn()), lead, enoughSafe)
            if (moves.count > 1) sampling.run(if (solvable) compareMs / 4 else compareMs)
            val visits = sampling.root.children.orEmpty().associate { it.line to it.visits }
            (0 until moves.count).sortedByDescending { visits[moves.lines[it]] ?: -moves.sizes[it] }
        }
        if (!solvable) return advice(candidates[0], BoxOutlook.UNKNOWN)
        if (best >= 0) goal += 2

        // First win, then by as many boxes as there is time to look for.
        while (goal <= position.left) {
            val lost = BooleanArray(moves.count)
            val found = firstThat(candidates, if (best >= 0) budget.part(compareMs) else budget, isAlone) { i, part ->
                works(i, goal, part).also { if (!it) lost[i] = true }
            }
            if (found != null) {
                best = found
                candidates = listOf(found) + (candidates - found)
                goal += 2
                continue
            }
            if (best >= 0) break
            val open = candidates.filter { !lost[it] }
            return if (open.isNotEmpty()) advice(open[0], BoxOutlook.UNKNOWN)
            else advice(trickiest(position, moves, candidates, 1 + lead, budget.part(3 * compareMs), isAlone), BoxOutlook.LOSS)
        }
        return if (best >= 0) advice(best, BoxOutlook.WIN) else advice(candidates[0], BoxOutlook.LOSS)
    }

    /**
     * Every line loses against someone who makes no mistake: picks the one with the fewest good answers.
     * @param goal margin that the other player needs from there
     */
    private fun trickiest(
        position: Position, moves: Position.Moves, candidates: List<Int>, goal: Int, budget: Budget, isAlone: Boolean
    ): Int {
        val good = FloatArray(moves.count) { 2f }
        stream(candidates, isAlone).forEach { i ->
            val after = Position(layout, position.drawn())
            val given = after.give(moves.lines[i])
            val answers = Position.Moves(layout.lines)
            after.list(answers)
            if (answers.count == 0) return@forEach
            try {
                val search = Search(after, memory, budget)
                good[i] = (0 until answers.count).count {
                    search.works(answers.lines[it], answers.sizes[it], answers.costs[it], goal - given)
                } / answers.count.toFloat()
            } catch (e: OutOfTime) {
                // the others may have been faster
            }
        }
        return candidates.minByOrNull { good[it] }!!
    }

    /** Tries several at the same time, and stops at the first success. */
    private fun firstThat(candidates: List<Int>, whole: Budget, isAlone: Boolean, works: (Int, Budget) -> Boolean): Int? {
        val budget = whole.part(LONGEST_MS)
        val found = AtomicInteger(-1)
        stream(candidates, isAlone).forEach { i ->
            if (budget.isOver) return@forEach
            try {
                if (works(i, budget)) {
                    found.compareAndSet(-1, i)
                    budget.stop()
                }
            } catch (e: OutOfTime) {
                // nothing is known about this one
            }
        }
        return found.get().takeIf { it >= 0 }
    }

    private fun stream(list: List<Int>, isAlone: Boolean) = if (isAlone) list.stream() else list.parallelStream()

    /** Is the end of the game close enough to be worked out? */
    fun isSolvable(free: BooleanArray) = free.count { it } <= MAX_SOLVABLE

    /** Margin of the player to move, when there is nothing to take. */
    internal fun exact(drawn: BooleanArray) = Search(Position(layout, drawn), memory, Budget.ofMillis(LONGEST_MS)).value(0)

    private companion object {
        /** Lines left from which it is worth trying to work out the game. */
        const val MAX_SOLVABLE = 43
        const val LONGEST_MS = 3_600_000L
    }
}

/** Boxes that can be taken one after the other. */
internal class BoxString(
    val boxes: Int,
    /** How many have to be left to pass the turn: 0 when that makes no sense. */
    val toLeave: Int,
    /** The line that takes the first box, and how many it closes. */
    val take: Int, val closes: Int,
    /** The line to draw to leave the last ones. */
    val leave: Int
)

/** The boxes, joined by the lines still to draw. A box can be taken when it has one line left. */
internal class Position(val layout: BoxLayout, drawn: BooleanArray) {
    private val around = layout.around
    private val sides = layout.sides
    val free = BooleanArray(layout.lines) { !drawn[it] }
    /** Lines left around each box. */
    private val open = IntArray(layout.boxes) { b -> around[b].count { free[it] } }
    /** Boxes not closed yet. */
    var left = open.count { it > 0 }
        private set
    private val history = IntArray(layout.lines)
    /** Number of lines drawn since the start; see [undo]. */
    var mark = 0
        private set
    private val seen = BooleanArray(layout.boxes)

    fun drawn() = BooleanArray(free.size) { !free[it] }

    /** @return how many boxes it closes */
    fun draw(line: Int): Int {
        free[line] = false
        history[mark++] = line
        var closed = 0
        for (box in sides[line]) if (box >= 0 && --open[box] == 0) closed++
        left -= closed
        return closed
    }

    fun undo(to: Int) {
        while (mark > to) {
            val line = history[--mark]
            free[line] = true
            for (box in sides[line]) if (box >= 0 && open[box]++ == 0) left++
        }
    }

    fun isSafe(line: Int): Boolean {
        val (a, b) = sides[line]
        return (a < 0 || open[a] >= 3) && (b < 0 || open[b] >= 3)
    }

    /** How many safe lines are not safe any more once this one is drawn. */
    fun spoils(line: Int): Int {
        var count = 0
        for (box in sides[line]) if (box >= 0 && open[box] == 3) {
            for (other in around[box]) if (other != line && free[other] && isSafe(other)) count++
        }
        return count
    }

    private fun across(line: Int, box: Int) = sides[line].let { if (it[0] == box) it[1] else it[0] }

    /** A line left around [box], other than [except]. */
    private fun way(box: Int, except: Int = -1): Int {
        for (line in around[box]) if (free[line] && line != except) return line
        return -1
    }

    /** Draws a line, and lets the other player take all the boxes it opens. @return how many */
    fun give(line: Int): Int {
        draw(line)
        return takeFrom(sides[line][0]) + takeFrom(sides[line][1])
    }

    private fun takeFrom(start: Int): Int {
        var box = start
        var taken = 0
        while (box >= 0 && open[box] == 1) {
            val line = way(box)
            box = across(line, box)
            taken += draw(line)
        }
        return taken
    }

    fun takeAll(): Int {
        var taken = 0
        for (box in open.indices) taken += takeFrom(box)
        return taken
    }

    /**
     * What there is to take, or null when there is nothing. Takes everything else first, so what is
     * left at the end is the best string to leave to the other player.
     */
    fun lastString(): BoxString? {
        val strings = ArrayList<BoxString>()
        for (box in open.indices) if (open[box] == 1) strings.add(string(box))
        return strings.minByOrNull { if (it.toLeave == 0) 0 else if (it.toLeave == 4) 1 else 2 }?.let {
            // Taking the others does not end the turn: only the last string can be left.
            if (strings.size == 1 || strings.size == 2 && it.toLeave == 4) it
            else BoxString(it.boxes, 0, it.take, it.closes, -1)
        }
    }

    private fun string(first: Int): BoxString {
        val take = way(first)
        val next = across(take, first)
        val closes = if (next >= 0 && open[next] == 1) 2 else 1
        var boxes = 1
        var line = take
        var box = next
        val path = arrayListOf(take)
        while (box >= 0 && open[box] <= 2) {
            boxes++
            if (open[box] == 1) {
                // The other end can be taken too: a ring that was opened.
                return BoxString(boxes, if (boxes >= 4) 4 else 0, take, closes, path[path.size / 2])
            }
            line = way(box, line)
            path.add(line)
            box = across(line, box)
        }
        return BoxString(boxes, if (boxes >= 2) 2 else 0, take, closes, path.last())
    }

    /** The different things to do when there is nothing to take. */
    class Moves(capacity: Int) {
        var count = 0
        val lines = IntArray(capacity)
        /** Length of the string of boxes that the line opens; 0 for a safe line. */
        val sizes = IntArray(capacity)
        /** What it costs to the other player to leave the last boxes instead of taking them. */
        val costs = IntArray(capacity)
        val scores = IntArray(capacity)

        fun add(line: Int, size: Int, cost: Int) {
            lines[count] = line
            sizes[count] = size
            costs[count++] = cost
        }
    }

    /**
     * Lists the moves, without those that amount to the same. Boxes with two lines left form
     * strings: it only matters how long they are and what they are attached to.
     * @return a number that is the same for all the positions that amount to the same
     */
    fun list(moves: Moves): Long {
        moves.count = 0
        var hash = 0L
        java.util.Arrays.fill(seen, false)
        for (box in open.indices) {
            if (open[box] >= 3) {
                var outside = false
                for (line in around[box]) {
                    if (!free[line]) continue
                    val next = across(line, box)
                    if (next >= 0 && (next < box || open[next] < 3)) continue
                    hash += key(next, box, 0)
                    if (next < 0 && outside) continue // two sides of a corner
                    if (next < 0) outside = true
                    moves.add(line, 0, 0)
                }
            } else if (open[box] == 2 && !seen[box]) {
                val first = way(box)
                val second = way(box, first)
                seen[box] = true
                length = 1
                val end = follow(box, first)
                if (end == box) {
                    hash += key(RING, RING, length)
                    moves.add(first, length, 8)
                } else {
                    val before = length
                    val otherEnd = follow(box, second)
                    hash += key(minOf(end, otherEnd), maxOf(end, otherEnd), length)
                    // Two boxes: cut in the middle, the other player cannot leave them.
                    val line = if (length == 2 && before == 1) second else first
                    moves.add(line, length, if (length >= 3) 4 else 0)
                }
            }
        }
        return hash
    }

    private var length = 0

    /** Follows the string of boxes that starts at [start]. @return the box it ends at */
    private fun follow(start: Int, way: Int): Int {
        var line = way
        var box = across(line, start)
        while (box >= 0 && open[box] == 2 && box != start) {
            seen[box] = true
            length++
            line = way(box, line)
            box = across(line, box)
        }
        return box
    }

    private fun key(a: Int, b: Int, size: Int): Long {
        var x = ((a + 4L) * 256 + b + 4) * 256 + size + 1
        x = (x xor (x ushr 30)) * -0x40a7b892e31b1a47L + -0x61c8864680b583ebL
        x = (x xor (x ushr 27)) * -0x6b2fb644ecceee15L
        return x xor (x ushr 31)
    }

    private companion object {
        const val RING = -3
    }
}

/**
 * Results that were worked out, to use them again. Each one is a single number, so that several
 * threads can share them: 40 bits to recognize the position, its margin between two limits, and the
 * line that worked.
 */
internal class Memory {
    private val entries = LongArray(SIZE)

    fun find(key: Long): Int {
        val entry = entries[key.toInt() and (SIZE - 1)]
        return if ((entry xor key) ushr 24 == 0L) (entry and 0xffffff).toInt() else NOTHING
    }

    fun store(key: Long, low: Int, high: Int, best: Int) {
        entries[key.toInt() and (SIZE - 1)] =
            (key ushr 24 shl 24) or ((low + 128L) shl 16) or ((high + 128L) shl 8) or (best + 1L)
    }

    companion object {
        private const val SIZE = 1 shl 20
        const val NOTHING = 0
        fun low(found: Int) = (found ushr 16) - 128
        fun high(found: Int) = (found ushr 8 and 0xff) - 128
        fun best(found: Int) = (found and 0xff) - 1
    }
}

/** Works out positions to the end of the game. */
internal class Search(private val position: Position, private val memory: Memory, private val budget: Budget) {
    private val lists = Array(position.layout.lines + 1) { Position.Moves(position.layout.lines) }
    private var depth = 0
    private val useful = IntArray(position.layout.lines)
    private var nodes = 0

    /** Margin of the player to move, when there is nothing to take. */
    fun value(guess: Int): Int {
        var low = -position.left
        var high = position.left
        var goal = guess.coerceIn(low, high).let { if ((it - low) % 2 != 0) it + 1 else it }
        while (low < high) {
            if (goal <= low) goal = low + 2
            if (atLeast(goal)) low = goal else high = goal - 2
            goal = if (low == goal) goal + 2 else goal - 2
        }
        return low
    }

    /**
     * Does this line win by at least [goal] boxes?
     * @param size and [cost] as in [Position.Moves]
     */
    fun works(line: Int, size: Int, cost: Int, goal: Int): Boolean {
        val mark = position.mark
        try {
            if (size == 0) {
                position.draw(line)
                return !atLeast(1 - goal)
            }
            // What opening boxes brings at the very best.
            if ((if (cost > 0) cost / 2 - size else position.left - 2 * size) < goal) return false
            // They take everything and play, or leave the last ones to me and I play.
            val taken = position.give(line)
            return !atLeast(1 - goal - taken) && (cost == 0 || atLeast(goal + taken - cost))
        } finally {
            position.undo(mark)
        }
    }

    /** A line that was found to win by at least [goal] boxes, or -1. */
    fun known(goal: Int): Int {
        val known = memory.find(position.list(lists[depth]))
        return if (known != Memory.NOTHING && Memory.low(known) >= goal) Memory.best(known) else -1
    }

    /** Can the player to move win by at least this many boxes? */
    fun atLeast(margin: Int): Boolean {
        val left = position.left
        if (margin <= -left) return true
        if (margin > left) return false
        // The margin is odd or even like the number of boxes.
        val goal = if ((margin + left) % 2 != 0) margin + 1 else margin
        if (++nodes and 1023 == 0) budget.check()

        val moves = lists[depth]
        val key = position.list(moves)
        val known = memory.find(key)
        var first = -1
        if (known != Memory.NOTHING) {
            if (Memory.low(known) >= goal) return true
            if (Memory.high(known) < goal) return false
            first = Memory.best(known)
        }
        for (i in 0 until moves.count) {
            val line = moves.lines[i]
            // A line that leaves few safe ones is quicker to try out.
            moves.scores[i] = if (line == first) Int.MAX_VALUE
            else 1000 * position.spoils(line) + minOf(useful[line], 999) - 100_000 * moves.sizes[i]
        }
        depth++
        var found = -1
        for (i in 0 until moves.count) {
            var top = i
            for (j in i + 1 until moves.count) if (moves.scores[j] > moves.scores[top]) top = j
            val line = moves.lines[top]
            val size = moves.sizes[top]
            val cost = moves.costs[top]
            moves.lines[top] = moves.lines[i]
            moves.sizes[top] = moves.sizes[i]
            moves.costs[top] = moves.costs[i]
            moves.scores[top] = moves.scores[i]
            if (works(line, size, cost, goal)) {
                found = line
                break
            }
        }
        depth--

        val now = memory.find(key)
        val low = if (now == Memory.NOTHING) -left else Memory.low(now)
        val high = if (now == Memory.NOTHING) left else Memory.high(now)
        if (found >= 0) {
            useful[found]++
            memory.store(key, maxOf(low, goal), high, found)
        } else {
            memory.store(key, low, minOf(high, goal - 2), if (now == Memory.NOTHING) -1 else Memory.best(now))
        }
        return found >= 0
    }
}

/** Compares lines by playing many games at random, while there are too many of them to work out. */
internal class Sampling(private val position: Position, private val lead: Int, private val enoughSafe: Int, seed: Long = 1) {
    class Node(val line: Int, val size: Int) {
        var visits = 0
        var wins = 0f
        /** Sum of the margins of the player who drew [line]. */
        var margins = 0f
        var children: Array<Node>? = null
    }

    val root = Node(-1, 0)
    private val moves = Position.Moves(position.layout.lines)
    private val order = IntArray(position.layout.lines)
    private val sizes = IntArray(position.layout.boxes)
    private val costs = IntArray(position.layout.boxes)
    private val path = ArrayList<Node>()
    private var random = seed

    private fun below(n: Int): Int {
        random = random xor (random shl 13)
        random = random xor (random ushr 7)
        random = random xor (random shl 17)
        return ((random ushr 33) * n ushr 31).toInt()
    }

    fun run(millis: Long) {
        val budget = Budget.ofMillis(millis)
        do repeat(50) { playOne() } while (!budget.isOver)
    }

    /** How often the player to move wins. */
    fun chance() = root.children.orEmpty().maxByOrNull { it.visits }?.let { it.wins / it.visits.coerceAtLeast(1) } ?: 0.5f

    private fun playOne() {
        path.clear()
        path.add(root)
        var node = root
        // Boxes won by the player to move minus the others, and whose turn it is.
        var margin = lead
        var mine = true
        while (true) {
            if (node.children == null && (node.visits >= 8 || node === root)) node.children = expand()
            val children = node.children
            if (children.isNullOrEmpty()) break
            node = select(node, children)
            path.add(node)
            if (node.size == 0) position.draw(node.line)
            else margin -= position.give(node.line)
            margin = -margin
            mine = !mine
        }
        margin += finish()
        position.undo(0)
        // The last player to move, then the other one, and so on.
        for (i in path.indices.reversed()) {
            margin = -margin
            val n = path[i]
            n.visits++
            n.margins += margin
            n.wins += if (margin > 0) 1f else if (margin == 0) 0.5f else 0f
        }
    }

    /**
     * The lines that give nothing. Once there are only a few of them, also those that give no more than
     * two boxes, to change who will have to open the big ones.
     */
    private fun expand(): Array<Node> {
        position.list(moves)
        val most = if ((0 until moves.count).count { moves.sizes[it] == 0 } > enoughSafe) 0 else 2
        val out = ArrayList<Node>()
        for (i in 0 until moves.count) if (moves.sizes[i] <= most) out.add(Node(moves.lines[i], moves.sizes[i]))
        if (out.none { it.size == 0 }) out.clear() // [finish] does that well
        out.shuffle(java.util.Random(below(1 shl 30).toLong()))
        return out.toTypedArray()
    }

    private fun select(node: Node, children: Array<Node>): Node {
        val logs = ln(node.visits + 1f)
        var best = children[0]
        var bestValue = -1f
        for (c in children) {
            if (c.visits == 0) return c
            val value = worth(c) + 0.6f * sqrt(logs / c.visits)
            if (value > bestValue) {
                bestValue = value
                best = c
            }
        }
        return best
    }

    private fun worth(n: Node) = (0.8f * n.wins + 0.2f * (0.5f * n.visits + 0.5f * n.margins / position.layout.boxes)) / n.visits

    /** Plays to the end. @return margin of the player to move */
    private fun finish(): Int {
        var count = 0
        for (line in position.free.indices) if (position.free[line]) order[count++] = line
        var turn = 1
        while (count > 0) {
            val i = below(count)
            val line = order[i]
            order[i] = order[--count]
            // A line that gives a box will always give one: no need to try it again.
            if (position.isSafe(line)) {
                position.draw(line)
                turn = -turn
            }
        }
        return turn * ending()
    }

    /** Margin of the player to move when every line gives boxes: opens the cheapest ones first. */
    private fun ending(): Int {
        var count = 0
        while (position.left > 0) {
            position.list(moves)
            var cheapest = 0
            for (i in 1 until moves.count) if (price(i) < price(cheapest)) cheapest = i
            costs[count] = moves.costs[cheapest]
            sizes[count++] = position.give(moves.lines[cheapest])
        }
        var margin = 0
        for (i in count - 1 downTo 0) {
            val all = sizes[i] + margin
            margin = -if (costs[i] > 0) maxOf(all, sizes[i] - costs[i] - margin) else all
        }
        return margin
    }

    private fun price(i: Int) = moves.sizes[i] + if (moves.costs[i] == 8) 100 else if (moves.sizes[i] > 3) 200 else 0
}
