package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** Where a board is on screen: its squares, [size] in each row, without the frame around them. */
class ChessGrid(val left: Float, val top: Float, val pitch: Float, val size: Int = 8) {
    val right get() = left + size * pitch
    val bottom get() = top + size * pitch

    fun scaled(by: Float) = ChessGrid(left * by, top * by, pitch * by, size)

    /** The same in a picture that starts at this point. */
    fun from(x: Int, y: Int) = ChessGrid(left - x, top - y, pitch, size)

    /** @param mySide the color at the bottom */
    fun center(square: Int, mySide: Int): Pt {
        val column = if (mySide > 0) Chess.file(square) else 7 - Chess.file(square)
        val row = if (mySide > 0) 7 - Chess.rank(square) else Chess.rank(square)
        return Pt(left + (column + 0.5f) * pitch, top + (row + 0.5f) * pitch)
    }
}

/**
 * @param squares what is on each square, numbered like in [Chess]
 * @param marks the two squares that are colored: where the last piece came from and went to; or none
 * @param mySide the color at the bottom of the screen
 * @param unclear squares that something passes over, or with a piece that looks like no other
 * @param covered squares under an arrow of our own drawing: something can be there and not be seen
 */
class ChessSight(
    val squares: IntArray, val marks: List<Int>, val mySide: Int, val unclear: Set<Int> = emptySet(), val covered: Set<Int> = emptySet()
) {
    val isSure get() = unclear.isEmpty()
    val isStart by lazy { squares.contentEquals(START) }

    /** Where the last piece came from and went to, if the colors tell. */
    val lastMove: Pair<Int, Int>? get() {
        if (marks.size != 2) return null
        val (from, to) = marks.sortedBy { squares[it] != 0 }
        return if (squares[from] == 0 && squares[to] != 0) from to to else null
    }

    fun isLike(other: ChessSight?) = other != null && squares.contentEquals(other.squares) && unclear == other.unclear && mySide == other.mySide

    private companion object {
        val START by lazy { ChessBoard.start().pieces() }
    }
}

/** What the pieces look like. Every game starts with the same ones on the same squares: enough to learn a new set. */
class ChessLooks internal constructor(
    /** For each kind, from the pawn to the king, one outline or more: see [ChessDetector.look]. */
    internal val outlines: List<List<FloatArray>>,
    /** Average color of the white ones and of the black ones; null for the usual set. */
    internal val colors: Pair<Int, Int>?
) {
    /** What covers less than that of a square is none of them: half of the smallest one. */
    internal val least: Float by lazy { maxOf(ChessDetector.LEAST, 0.45f * outlines.minOf { kind -> kind.minOf { it.sum() / it.size } }) }

    /** The parts of a square where none of them goes, those nearest to each corner first. */
    internal val free: List<IntArray> by lazy {
        val n = ChessDetector.CELLS
        (0..3).map { corner ->
            val x0 = if (corner % 2 == 0) 0 else n - 1
            val y0 = if (corner / 2 == 0) 0 else n - 1
            (0 until n * n).filter { k -> outlines.all { kind -> kind.all { it[k] < 0.15f } } }
                .filter { (it % n < n / 2) == (x0 == 0) && (it / n < n / 2) == (y0 == 0) }
                .sortedBy { abs(it % n - x0) + abs(it / n - y0) }.toIntArray()
        }
    }

    companion object {
        val USUAL by lazy { ChessLooks(ChessPieces.OUTLINES, null) }
    }
}

object ChessDetector {
    /**
     * Eight rows of eight squares, or more, over the whole width of the screen. The bottom right one is
     * light, whoever plays at the bottom.
     * @param known where the board was the last time: that is much faster to check
     */
    fun find(f: Frame, known: ChessGrid? = null, size: Int = 8): ChessGrid? {
        if (known != null && known.size == size && isThere(f, known)) return known
        var best: ChessGrid? = null
        var most = 0f
        var left = 0f
        while (left <= f.width * 0.05f) {
            val pitch = (f.width - 2 * left) / size
            var top = f.height * 0.1f
            while (top + size * pitch < f.height) {
                if (match(f, left, top, pitch, size) >= ENOUGH * size * size) {
                    val grid = ChessGrid(left, top, pitch, size)
                    val edges = edges(f, grid)
                    if (edges > most) {
                        most = edges
                        best = grid
                    }
                }
                top += 2
            }
            left += 2
        }
        return best?.let { adjust(f, it) }
    }

    /** Whether a board that was found before still is at this place. The part of the screen around it is enough. */
    fun isThere(f: Frame, g: ChessGrid) = match(f, g.left, g.top, g.pitch, g.size) >= ENOUGH_AGAIN * g.size * g.size

    /** How many of the squares have the color that they should have, near their corners; 0 when this is no board. */
    private fun match(f: Frame, left: Float, top: Float, pitch: Float, size: Int): Int {
        val mean = FloatArray(6)
        val colors = IntArray(size * size)
        val half = size / 2f
        val x0 = left + 0.09f * pitch
        val y0 = top + 0.09f * pitch
        // Most places are ruled out by their first rows.
        for (rows in intArrayOf(2, size)) {
            mean.fill(0f)
            for (i in 0 until rows * size) {
                val c = f.at((x0 + i % size * pitch).toInt(), (y0 + i / size * pitch).toInt())
                colors[i] = c
                val k = (i / size + i % size) % 2 * 3
                mean[k] += c.red / (rows * half)
                mean[k + 1] += c.green / (rows * half)
                mean[k + 2] += c.blue / (rows * half)
            }
            if (mean[0] + mean[1] + mean[2] < mean[3] + mean[4] + mean[5] + 75) return 0
        }
        fun gap(c: Int, k: Int) = abs(c.red - mean[k]) + abs(c.green - mean[k + 1]) + abs(c.blue - mean[k + 2])
        return (0 until size * size).count { i ->
            val k = (i / size + i % size) % 2 * 3
            gap(colors[i], k) < 0.7f * gap(colors[i], 3 - k)
        }
    }

    /** How much the colors change where there should be a line between two squares. */
    private fun edges(f: Frame, g: ChessGrid): Float {
        val sides = FloatArray(6)
        fun gap(x0: Float, y0: Float, x1: Float, y1: Float): Float {
            sides.fill(0f)
            f.blend(x0, y0, sides, 0)
            f.blend(x1, y1, sides, 3)
            return minOf(abs(sides[0] - sides[3]) + abs(sides[1] - sides[4]) + abs(sides[2] - sides[5]), 200f)
        }
        var sum = 0f
        for (line in 1 until g.size) for (i in 0 until g.size) for (along in EDGE_SPOTS) {
            val across = (i + along) * g.pitch
            val at = line * g.pitch
            sum += gap(g.left + at - 1, g.top + across, g.left + at + 1, g.top + across)
            sum += gap(g.left + across, g.top + at - 1, g.left + across, g.top + at + 1)
        }
        return sum
    }

    /** Finds the exact place of the lines between the squares, a few pixels away at most. */
    fun adjust(f: Frame, start: ChessGrid): ChessGrid {
        var best = start
        for (step in floatArrayOf(1f, 0.5f, 0.25f)) {
            val from = best
            var most = -1f
            for (dx in -2..2) for (dy in -2..2) for (wider in -2..2) {
                // Wider on both sides.
                val g = ChessGrid(from.left + dx * step - wider * step / 2, from.top + dy * step - wider * step / 2, from.pitch + wider * step / from.size, from.size)
                val sum = edges(f, g)
                if (sum > most) {
                    most = sum
                    best = g
                }
            }
        }
        return best
    }

    // --- What is around the board ---

    /** How many lines the header is lower than on most phones: some have a higher bar at the top of the screen. */
    fun lowerHeader(turn: Turn) = (turn.y - TURN_Y).roundToInt()

    /**
     * Each player has a small knight of their color next to their picture.
     * @param f every pixel of the screen, or its upper part
     * @param isRight whether I am on the right
     * @param lower see [lowerHeader]
     * @return my color, or 0 when it is not clear
     */
    fun mySide(f: Frame, screenWidth: Int, isRight: Boolean, lower: Int = 0): Int {
        val u = screenWidth / 720f
        val top = 100 + 2 * lower
        fun white(x: Float) = (0 until 45 * 60).count { i ->
            f.at(((x + i % 45) * u).toInt(), ((top + i / 45) * u).toInt()).let { minOf(it.red, it.green, it.blue) } > 150
        }
        val left = white(290f)
        val right = white(385f)
        val mine = if (isRight) right else left
        val theirs = if (isRight) left else right
        return if (mine > 2 * theirs + 100) Chess.WHITE else if (theirs > 2 * mine + 100) Chess.BLACK else 0
    }

    /** The part of a frame of [height] lines that [isLive] and [isMyTurn] need: then all but its last [BESIDE] lines count. */
    fun under(g: ChessGrid, height: Int): Area {
        val top = (g.bottom + UNDER).toInt()
        return Area(0, top - BESIDE, Frame.WORK_WIDTH, minOf(height - BOTTOM, top + 90) + BESIDE)
    }

    /**
     * Under the board, two arrows show the earlier moves. The one on the right only shines then.
     * @param f the frame, or only what is [under] the board
     * @param end the first line of it that does not count any more
     */
    fun isLive(f: Frame, g: ChessGrid, end: Int = f.height - BOTTOM): Boolean {
        val y0 = (g.bottom + UNDER).toInt().coerceAtMost(f.height)
        for (y in y0 until minOf(end, y0 + 90)) for (x in 278 until 302) {
            val c = f.at(x, y)
            if (minOf(c.red, c.green, c.blue) < 215) continue
            // The text of the button stops before it.
            val isArrow = (1..14).all { d -> f.at(276 - d / 2, y - 7 + d).let { minOf(it.red, it.green, it.blue) } < 150 }
            if (isArrow) return false
        }
        return true
    }

    /** Between these arrows, it is written on blue that it is my turn. That stays even under a notification. */
    fun isMyTurn(f: Frame, g: ChessGrid, end: Int = f.height - BOTTOM): Boolean {
        val y0 = (g.bottom + UNDER).toInt()
        val y1 = minOf(end, y0 + 70)
        var blue = 0
        for (y in y0 until y1 step 2) for (x in 110 until 250 step 2) {
            val c = f.at(x, y)
            if (c.blue > 170 && c.green in 110..200 && c.red < 110) blue++
        }
        return blue > 0.3f * (y1 - y0) / 2 * 70
    }

    /**
     * The time that I have left, such as "4:56", in seconds; null when it cannot be read.
     * @param f every pixel of the screen, or its upper part
     * @param lower see [lowerHeader]
     */
    fun clock(f: Frame, screenWidth: Int, isRight: Boolean, lower: Int = 0): Int? {
        val u = screenWidth / 720f
        val top = ((108 + 2 * lower) * u).toInt()
        val bottom = ((158 + 2 * lower) * u).toInt()
        val area = if (isRight) Area((524 * u).toInt(), top, (652 * u).toInt(), bottom) else Area((72 * u).toInt(), top, (194 * u).toInt(), bottom)
        if (area.top < 0 || area.bottom > f.height || area.right > f.width) return null
        val text = Ink(area.width, area.height, FloatArray(area.width * area.height) {
            val c = f.pixels[(area.top + it / area.width) * f.width + area.left + it % area.width]
            ((maxOf(c.red, c.green, c.blue) - 70) / 140f).coerceIn(0f, 1f)
        })
        val digits = text.shapes.filter { it.height in (14 * u).toInt()..(34 * u).toInt() && it.width < 1.1f * it.height }.sortedBy { it.x0 }
        if (digits.size !in 1..8) return null
        val dots = text.shapes.filter { it.height < 9 * u && it.width < 9 * u && it.height >= 2 * u }
        for (d in digits) text.recognize(d, OpenSans.BOLD.take(10))
        if (digits.any { it.character !in 0..9 } || digits.any { abs(it.y1 - digits[0].y1) > 3 * u }) return null
        val numbers = arrayListOf(digits[0].character)
        for ((a, b) in digits.zipWithNext()) {
            if (dots.count { it.x0 >= a.x1 - 2 && it.x1 <= b.x0 + 2 } >= 2) numbers.add(b.character)
            else numbers[numbers.lastIndex] = numbers.last() * 10 + b.character
        }
        return if (numbers.size > 3 || numbers.drop(1).any { it > 59 }) null else numbers.fold(0) { sum, n -> sum * 60 + n }
    }

    // --- The pieces ---

    /**
     * @param f every pixel of the screen
     * @param g the board, in pixels of [f]
     * @param side my color, or 0 to guess it from the pieces
     */
    fun read(f: Frame, g: ChessGrid, side: Int, looks: ChessLooks = ChessLooks.USUAL): ChessSight? = ChessReader().read(f, g, side, looks)

    /** Puts together what is on each square, row by row from the top left of the screen. */
    internal fun sight(cells: List<Cell>, kinds: List<Kind?>, side: Int, looks: ChessLooks): ChessSight? {
        val taken = cells.filter { it.isTaken }
        if (taken.size !in 2..MOST_TAKEN) return null
        // There are never more than that: the faintest ones are something else.
        val odd = taken.sortedBy { it.covered }.take(maxOf(0, taken.size - 32))
        // Two groups of colors: the lightest one is white.
        val (white, black) = looks.colors ?: groups(taken.map { it.color })
        val unclear = HashSet<Int>()
        val pieces = IntArray(64)
        for ((i, cell) in cells.withIndex()) {
            if (cell.isDoubtful || cell in odd) unclear.add(i)
            val kind = kinds[i] ?: continue
            if (!kind.isClear) unclear.add(i)
            val toWhite = gap(cell.color, white)
            val toBlack = gap(cell.color, black)
            if (minOf(toWhite, toBlack) > 0.6f * maxOf(toWhite, toBlack)) unclear.add(i)
            pieces[i] = if (toWhite < toBlack) kind.piece else -kind.piece
        }
        val mine = if (side != 0) side else guessSide(pieces)
        val squares = IntArray(64)
        fun square(i: Int) = if (mine > 0) Chess.square(i % 8, 7 - i / 8) else Chess.square(7 - i % 8, i / 8)
        for (i in 0 until 64) squares[square(i)] = pieces[i]
        return ChessSight(
            squares, marks(cells).map(::square), mine, unclear.mapTo(HashSet(), ::square),
            cells.indices.filter { cells[it].isUnderArrow }.mapTo(HashSet(), ::square)
        )
    }

    /** What a piece looks like: [piece] is its kind, from the pawn to the king. */
    internal class Kind(val piece: Int, val isClear: Boolean)

    /** The kind of a piece, and whether there is no doubt about it. */
    internal fun recognize(cell: Cell, outlines: List<List<FloatArray>>): Kind {
        val closest = outlines.map { some -> some.map { it to cell.distance(it) }.minByOrNull { it.second }!! }
        val best = closest.indices.minByOrNull { closest[it].second }!!
        val (outline, away) = closest[best]
        // Some differ by a few parts only: then these are the ones that count.
        val isClear = closest.indices.all { other ->
            other == best || closest[other].second - away > SURE * Cell.distance(outline, closest[other].first, 0, 0, hidden = cell.hidden)
        }
        return Kind(best + 1, isClear && away < 0.3f * cell.seen(outline))
    }

    /**
     * Learns the look of the pieces, when they are all where they start.
     * @param mySide the color at the bottom, or 0 when it is not known: white is the lightest one
     * @return null when this is not the start of a game
     */
    fun learn(f: Frame, g: ChessGrid, mySide: Int): ChessLooks? {
        val cells = List(64) { look(f, g, it) }
        if (cells.withIndex().any { (i, cell) -> cell.isDoubtful || cell.isTaken != (i / 8 in intArrayOf(0, 1, 6, 7)) }) return null
        val top = mix(cells.take(16).map { it.color })
        val bottom = mix(cells.takeLast(16).map { it.color })
        if (gap(top, bottom) < 60) return null
        val side = if (mySide != 0) mySide else kingSide(cells) ?: if (light(bottom) > light(top)) Chess.WHITE else Chess.BLACK
        val outlines = (1..6).map { kind ->
            val some = (0 until 64).filter { i ->
                cells[i].isTaken && kind == if (i / 8 == 1 || i / 8 == 6) Chess.PAWN else START[if (side > 0) i % 8 else 7 - i % 8]
            }
            // The edge of a piece can have the color of one kind of squares.
            some.groupBy { i -> (i / 8 < 2) to (i / 8 + i % 8) % 2 }.values.map { same ->
                FloatArray(CELLS * CELLS) { k -> same.sumOf { cells[it].outline[k].toDouble() }.toFloat() / same.size }
            }
        }
        // Each one has to be told from the others.
        for (a in outlines.indices) for (b in 0 until a) for (one in outlines[a]) for (other in outlines[b]) {
            if (Cell.distance(one, other, 0, 0) < 0.02f * CELLS * CELLS) return null
        }
        return ChessLooks(outlines, if (side > 0) bottom to top else top to bottom)
    }

    /**
     * My color, by which one of the two pieces in the middle of the first rows looks more like a king, and
     * which one like a queen; null when that is not clear.
     */
    private fun kingSide(cells: List<Cell>): Int? {
        fun gap(i: Int, kind: Int) = ChessLooks.USUAL.outlines[kind - 1].minOf { cells[i].distance(it) }
        // White sees the queen on the left.
        val asWhite = listOf(0, 56).sumOf { (gap(it + 3, Chess.QUEEN) + gap(it + 4, Chess.KING)).toDouble() }
        val asBlack = listOf(0, 56).sumOf { (gap(it + 3, Chess.KING) + gap(it + 4, Chess.QUEEN)).toDouble() }
        return if (asWhite < 0.8 * asBlack) Chess.WHITE else if (asBlack < 0.8 * asWhite) Chess.BLACK else null
    }

    /** One square. */
    internal class Cell(
        /** How much each of its [CELLS] x [CELLS] parts differs from the empty square, from 0 to 1. */
        val outline: FloatArray,
        /** Color of what is on it. */
        val color: Int,
        val background: Int,
        /** The parts that our own drawing hides, and why, or null: see [BoardCover.By]. */
        val hidden: ByteArray? = null,
        /** See [ChessLooks.least]. */
        least: Float = LEAST,
        /** Nothing can be told about it. */
        isLost: Boolean = false
    ) {
        val covered = sum(outline) / (hidden?.count { it == VISIBLE } ?: outline.size).coerceAtLeast(1)
        private val height = (0 until CELLS).count { y -> (0 until CELLS).any { outline[y * CELLS + it] > 0.6f } }

        /** A piece; neither one of the dots that show where the chosen piece can go, nor dark lines in the wood. */
        val isTaken = !isLost && covered > least && height > CELLS * 0.45f
        /** Neither that nor an empty square: something passes over it. */
        val isDoubtful = isLost || !isTaken && covered > maxOf(0.12f, 0.8f * least) || covered > 0.75f

        /** An arrow of ours can hide a pawn there; what is only under a frame is seen well enough. */
        val isUnderArrow = hidden != null && hidden.count { it == BoardCover.By.ARROW.ordinal.toByte() } > 0.06f * hidden.size

        /** With a piece that may be a bit aside. */
        fun distance(other: FloatArray): Float {
            var best = Float.MAX_VALUE
            for (dy in -1..1) for (dx in -1..1) best = minOf(best, distance(outline, other, dx, dy, best, hidden))
            return best
        }

        /** How large the part of an outline is that our drawing leaves. */
        fun seen(other: FloatArray): Float {
            if (hidden == null) return other.sum()
            var sum = 0f
            for (k in other.indices) if (hidden[k] == VISIBLE) sum += other[k]
            return sum
        }

        companion object {
            const val VISIBLE: Byte = 0

            private fun sum(outline: FloatArray): Float {
                var sum = 0f
                for (v in outline) sum += v
                return sum
            }

            /** How many parts differ, or any number above [most]. What is [hidden] in [a] does not count. */
            fun distance(a: FloatArray, b: FloatArray, dx: Int, dy: Int, most: Float = Float.MAX_VALUE, hidden: ByteArray? = null): Float {
                var sum = 0f
                for (y in 0 until CELLS) {
                    val row = y + dy
                    val isRow = row in 0 until CELLS
                    for (x in 0 until CELLS) {
                        val k = row * CELLS + x + dx
                        val isInside = isRow && x + dx in 0 until CELLS
                        if (hidden != null && isInside && hidden[k] != VISIBLE) continue
                        val gap = (if (isInside) a[k] else 0f) - b[y * CELLS + x]
                        sum += gap * gap
                    }
                    if (sum > most) break
                }
                return sum
            }
        }
    }

    /**
     * @param i the square, row by row from the top left of the screen
     * @param looks the pieces, when they are known
     * @param hidden what our own drawing hides of it, see [Cell.hidden]
     */
    internal fun look(f: Frame, g: ChessGrid, i: Int, looks: ChessLooks? = null, hidden: ByteArray? = null): Cell {
        val smallest = looks?.least ?: LEAST
        val size = g.pitch * 0.9f / CELLS
        val x0 = g.left + (i % 8 + 0.05f) * g.pitch
        val y0 = g.top + (i / 8 + 0.05f) * g.pitch
        val darkest = IntArray(CELLS * CELLS)
        val colors = IntArray(CELLS * CELLS)
        means(f, x0, y0, size, colors, darkest)
        // No piece goes as far as the corners: between them, the empty square goes smoothly from one to the other.
        val corners = IntArray(4)
        var known = 0
        for (corner in 0..3) {
            val color = if (hidden == null) corner(colors, corner) else corner(colors, hidden, (looks ?: ChessLooks.USUAL).free[corner]) ?: continue
            corners[known++] = color
        }
        if (known == 0) return Cell(FloatArray(colors.size), 0, 0, hidden, smallest, isLost = true)
        val background = middle(corners, known)
        // One of them may be hidden by something else.
        val ends = IntArray(4) { k -> if (known < 4 || gap(corners[k], background) >= 90) background else corners[k] }
        val red = FloatArray(4) { ends[it].red.toFloat() }
        val green = FloatArray(4) { ends[it].green.toFloat() }
        val blue = FloatArray(4) { ends[it].blue.toFloat() }
        /** Whatever can be the edge of a piece, even a very thin line. */
        val isEdge = BooleanArray(colors.size)
        val gaps = FloatArray(colors.size)
        var clear = 0
        var sum = 0.0
        for (k in colors.indices) {
            if (hidden != null && hidden[k] != Cell.VISIBLE) {
                // A piece may go on under the arrow; nothing is under the frame.
                isEdge[k] = hidden[k] == BoardCover.By.ARROW.ordinal.toByte()
                continue
            }
            val x = (k % CELLS - 0.5f) / (CELLS - 2)
            val y = (k / CELLS - 0.5f) / (CELLS - 2)
            val c = colors[k]
            val r = (1 - y) * ((1 - x) * red[0] + x * red[1]) + y * ((1 - x) * red[2] + x * red[3])
            val gr = (1 - y) * ((1 - x) * green[0] + x * green[1]) + y * ((1 - x) * green[2] + x * green[3])
            val b = (1 - y) * ((1 - x) * blue[0] + x * blue[1]) + y * ((1 - x) * blue[2] + x * blue[3])
            val shade = (c.red + c.green + c.blue) / (r + gr + b + 1)
            // Wood has lighter and darker lines, and the frame of the board throws a shadow on it.
            val near = shade.coerceIn(0.93f, 1.07f)
            val gap = abs(c.red - near * r) + abs(c.green - near * gr) + abs(c.blue - near * b)
            isEdge[k] = gap > 45 || r + gr + b - darkest[k] > 130
            val isNearSide = i % 8 == 0 && x < 0.1f || i % 8 == 7 && x > 0.9f || i / 8 == 0 && y < 0.1f || i / 8 == 7 && y > 0.9f
            gaps[k] = if (isNearSide) {
                val far = shade.coerceIn(0.8f, 1.12f)
                abs(c.red - far * r) + abs(c.green - far * gr) + abs(c.blue - far * b)
            } else gap
            if (gaps[k] > 75) {
                clear++
                sum += gaps[k]
            }
        }
        // The edge is where the color is half way: that is the same outline on light squares and on dark ones.
        val usual = if (clear < 8) 0f else (sum / clear).toFloat()
        val least = maxOf(30f, 0.25f * usual)
        val outline = FloatArray(gaps.size) { ((gaps[it] - least) / maxOf(45f, 0.35f * usual)).coerceIn(0f, 1f) }
        fillHoles(outline, isEdge, hidden)
        return Cell(outline, piece(colors, outline), background, hidden, smallest)
    }

    /** The color of a corner of a square, 0 and 1 at the top, 2 and 3 at the bottom. */
    private fun corner(colors: IntArray, corner: Int): Int {
        val k = (if (corner / 2 == 0) 0 else CELLS - 2) * CELLS + if (corner % 2 == 0) 0 else CELLS - 2
        return mix4(colors[k], colors[k + 1], colors[k + CELLS], colors[k + CELLS + 1])
    }

    /** The same from the nearest parts that our drawing leaves. */
    private fun corner(colors: IntArray, hidden: ByteArray, free: IntArray): Int? {
        val near = IntArray(4)
        var n = 0
        for (k in free) if (hidden[k] == Cell.VISIBLE) {
            near[n++] = colors[k]
            if (n == 4) return mix4(near[0], near[1], near[2], near[3])
        }
        return if (n < 2) null else mix(near.take(n))
    }

    private fun mix4(a: Int, b: Int, c: Int, d: Int) =
        argb((a.red + b.red + c.red + d.red) / 4, (a.green + b.green + c.green + d.green) / 4, (a.blue + b.blue + c.blue + d.blue) / 4)

    /** The average color of what is on a square. */
    private fun piece(colors: IntArray, outline: FloatArray): Int {
        var r = 0
        var g = 0
        var b = 0
        var n = 0
        for (k in colors.indices) if (outline[k] > 0.6f) {
            r += colors[k].red
            g += colors[k].green
            b += colors[k].blue
            n++
        }
        return if (n == 0) 0 else argb(r / n, g / n, b / n)
    }

    /** Inside, a white piece can have the same color as a light square: only its edge tells where it is. */
    private fun fillHoles(outline: FloatArray, isEdge: BooleanArray, hidden: ByteArray?) {
        val isOutside = BooleanArray(outline.size)
        val stack = IntArray(outline.size)
        var n = 0
        fun visit(x: Int, y: Int) {
            val i = y * CELLS + x
            if (x !in 0 until CELLS || y !in 0 until CELLS || isOutside[i] || isEdge[i]) return
            isOutside[i] = true
            stack[n++] = i
        }
        for (i in 0 until CELLS) {
            visit(i, 0)
            visit(i, CELLS - 1)
            visit(0, i)
            visit(CELLS - 1, i)
        }
        while (n > 0) {
            val i = stack[--n]
            val x = i % CELLS
            val y = i / CELLS
            visit(x - 1, y)
            visit(x + 1, y)
            visit(x, y - 1)
            visit(x, y + 1)
        }
        for (i in outline.indices) {
            if (!isOutside[i] && outline[i] < 1f && (hidden == null || hidden[i] == Cell.VISIBLE) && isInside(isOutside, i)) outline[i] = 1f
        }
    }

    /** Not on the edge, which is blurred. */
    private fun isInside(isOutside: BooleanArray, i: Int): Boolean {
        val x = i % CELLS
        val y = i / CELLS
        return x in 1..CELLS - 2 && y in 1..CELLS - 2 && !isOutside[i - 1] && !isOutside[i + 1] && !isOutside[i - CELLS] && !isOutside[i + CELLS]
    }

    /** The average color of each part of a square that starts at ([x0], [y0]), and how light its darkest pixel is. */
    private fun means(f: Frame, x0: Float, y0: Float, size: Float, colors: IntArray, darkest: IntArray) {
        val left = IntArray(CELLS)
        val right = IntArray(CELLS)
        for (i in 0 until CELLS) {
            val x = x0 + i * size
            left[i] = x.toInt()
            right[i] = (x + size - 0.5f).toInt().coerceAtLeast(left[i])
        }
        for (row in 0 until CELLS) {
            val y = y0 + row * size
            val top = y.toInt()
            val bottom = (y + size - 0.5f).toInt().coerceAtLeast(top)
            for (column in 0 until CELLS) {
                var least = 765
                var r = 0
                var g = 0
                var b = 0
                for (py in top..bottom) {
                    val line = py.coerceIn(0, f.height - 1) * f.width
                    for (px in left[column]..right[column]) {
                        val c = f.pixels[line + px.coerceIn(0, f.width - 1)]
                        r += c.red
                        g += c.green
                        b += c.blue
                        val light = c.red + c.green + c.blue
                        if (light < least) least = light
                    }
                }
                val n = (bottom - top + 1) * (right[column] - left[column] + 1)
                darkest[row * CELLS + column] = least
                colors[row * CELLS + column] = argb(r / n, g / n, b / n)
            }
        }
    }

    /** The two squares that do not have the usual color of their kind, or none. */
    private fun marks(cells: List<Cell>): List<Int> {
        val usual = (0..1).map { k ->
            val some = cells.filterIndexed { i, _ -> (i / 8 + i % 8) % 2 == k }.map { it.background }
            argb(middle(some.map { it.red }), middle(some.map { it.green }), middle(some.map { it.blue }))
        }
        val difference = cells.mapIndexed { i, cell ->
            val c = cell.background
            val u = usual[(i / 8 + i % 8) % 2]
            // Darker is only a shadow.
            val shade = ((c.red + c.green + c.blue) / (u.red + u.green + u.blue + 1f)).coerceAtMost(1.15f)
            (abs(c.red - shade * u.red) + abs(c.green - shade * u.green) + abs(c.blue - shade * u.blue)) / shade.coerceAtMost(1f)
        }
        val most = cells.indices.sortedByDescending { difference[it] }
        return if (difference[most[1]] > 45 && difference[most[1]] > 1.5f * difference[most[2]]) most.take(2) else emptyList()
    }

    /** Pawns go away from the side of their player, and the king rarely does. */
    private fun guessSide(kinds: IntArray): Int {
        var sum = 0
        for ((i, kind) in kinds.withIndex()) {
            val weight = if (abs(kind) == Chess.PAWN) 2 else if (abs(kind) == Chess.KING) 3 else 1
            if (kind != 0) sum += weight * (i / 8 * 2 - 7) * if (kind > 0) 1 else -1
        }
        return if (sum >= 0) Chess.WHITE else Chess.BLACK
    }

    private fun groups(colors: List<Int>): Pair<Int, Int> {
        var white = colors.maxByOrNull { light(it) }!!
        var black = colors.minByOrNull { light(it) }!!
        repeat(4) {
            val (a, b) = colors.partition { gap(it, white) < gap(it, black) }
            if (a.isEmpty() || b.isEmpty()) return white to black
            white = mix(a)
            black = mix(b)
        }
        return if (light(white) >= light(black)) white to black else black to white
    }

    private fun light(c: Int) = 3 * c.red + 6 * c.green + c.blue
    private fun middle(values: List<Int>) = values.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
    private fun middle(colors: IntArray, count: Int) = colors.take(count).let { some -> argb(middle(some.map { it.red }), middle(some.map { it.green }), middle(some.map { it.blue })) }
    private fun gap(a: Int, b: Int) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)
    private fun mix(colors: List<Int>) = if (colors.isEmpty()) 0 else
        argb(colors.sumOf { it.red } / colors.size, colors.sumOf { it.green } / colors.size, colors.sumOf { it.blue } / colors.size)

    /** Along the side of a square, where no piece goes. */
    private val EDGE_SPOTS = floatArrayOf(0.08f, 0.92f)
    private const val MOST_TAKEN = 36
    /** Share of a square that even the smallest pawn covers. */
    internal const val LEAST = 0.085f
    /** Parts of a square in each direction. */
    internal const val CELLS = 20
    /** From 0, half way between two kinds of pieces, to 1. */
    private const val SURE = 0.15f
    /** Share of the squares that is enough to recognize the board. Some are colored, or hidden by a big piece. */
    private const val ENOUGH = 0.875f
    /** The same where it was already: our own drawing hides a bit of it. */
    private const val ENOUGH_AGAIN = 0.75f
    // Lines of the frame: between the board and the buttons under it, around those, and at the very end of the screen.
    private const val UNDER = 110
    /** Where "À votre tour" is in the header. */
    private const val TURN_Y = 103.5f
    const val BESIDE = 8
    private const val BOTTOM = 40
    private val START = intArrayOf(Chess.ROOK, Chess.KNIGHT, Chess.BISHOP, Chess.QUEEN, Chess.KING, Chess.BISHOP, Chess.KNIGHT, Chess.ROOK)
}
