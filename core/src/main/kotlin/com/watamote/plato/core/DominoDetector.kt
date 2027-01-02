package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Where dominoes are played on the screen: a square.
 * @param unit pixels for one pixel of a screen that is 720 wide, where everything was measured
 */
data class DominoBoard(
    val top: Float, val unit: Float,
    /** Where the time runs: under the board for me, above it for the other player. */
    val isMyTurn: Boolean,
    /** The one of the time that is left. */
    internal val color: Int = 0
) {
    val bottom get() = top + SIZE * unit

    /** The same one in a picture with [scale] times more pixels in each direction, without its first [skipped] rows. */
    fun scaled(scale: Float, skipped: Float = 0f) = DominoBoard(top * scale - skipped, unit * scale, isMyTurn, color)

    companion object {
        const val LEFT = 52f
        const val RIGHT = 668f
        const val SIZE = 618f
        /** Height of the two places where the time can be. */
        const val BAR = 14f
    }
}

/** A tile on the screen. @param area without its outline */
class DominoTile(
    val area: Area,
    /** The value on the left or at the top, then the other one. */
    val first: Int, val second: Int,
    /** The color of the tile itself. */
    internal val color: Int
) {
    val number = Domino.tile(first, second)
    val isWide get() = area.width > area.height
    val isDouble get() = first == second
    internal val thickness get() = minOf(area.width, area.height).toFloat()
    val center get() = Pt((area.left + area.right) / 2f, (area.top + area.bottom) / 2f)

    /** The middle of the pips of one of its two halves. */
    internal fun half(second: Boolean): Pt {
        val away = (if (second) 1 else -1) * 0.254f * maxOf(area.width, area.height)
        return if (isWide) Pt(center.x + away, center.y) else Pt(center.x, center.y + away)
    }

    override fun toString() = "$first${if (isWide) "-" else "|"}$second"
}

/** A place where a tile can be added. @param at on the edge of the last tile there, which goes on towards [dx], [dy] */
class DominoEnd(val value: Int, val isDouble: Boolean, val at: Pt, val dx: Int, val dy: Int)

/** The tiles that were played, and how they hold together. */
class DominoLine(
    val tiles: List<DominoTile>,
    /** As in [DominoChain]: both ends of the line, then the sides of the spinner that were used or can be. */
    val ends: List<DominoEnd?>,
    /** The number of the double in the middle of a cross, or else of the only double; null when nothing tells. */
    val spinner: Int?,
    /** More than two tiles go from it. */
    val isCross: Boolean
) {
    val mask = tiles.fold(0) { m, t -> m or (1 shl t.number) }

    /** The sides of a double where nothing was played yet are only known when it is the spinner. */
    private fun end(end: Int, spinner: Int?) = ends[end] ?: spinner?.let { number ->
        tiles.find { it.number == number }?.let { DominoDetector.joints(0, it) }?.get(end - 2)?.run { DominoEnd(value, true, at, dx, dy) }
    }

    /** Around the place where a tile would go at an [end], as far as we can guess. */
    fun place(tile: Int, end: Int, spinner: Int?, board: DominoBoard): Area {
        val size = tiles.firstOrNull()?.thickness ?: (60 * board.unit)
        val isDouble = Domino.isDouble(tile)
        /** Around a point, for a tile that goes on this way. */
        fun area(x: Float, y: Float, dx: Int): Area {
            val isWide = (dx != 0) != isDouble
            val w = if (isWide) LENGTH * size else size
            val h = if (isWide) size else LENGTH * size
            return Area((x - w / 2).roundToInt(), (y - h / 2).roundToInt(), (x + w / 2).roundToInt(), (y + h / 2).roundToInt())
        }
        val middle = (DominoBoard.LEFT + DominoBoard.RIGHT) / 2 * board.unit
        val e = end(end, spinner) ?: return area(middle, (board.top + board.bottom) / 2, if (isDouble) 0 else 1)
        val depth = if (isDouble) size else LENGTH * size
        // A double across the end of a line that follows the edge sticks out by half a tile.
        val over = size / 2
        fun isFree(a: Area) = a.left > DominoBoard.LEFT * board.unit - over && a.right < DominoBoard.RIGHT * board.unit + over &&
            a.top > board.top + DominoBoard.BAR * board.unit - over && a.bottom < board.bottom - DominoBoard.BAR * board.unit + over &&
            tiles.none { it.area.left < a.right && it.area.right > a.left && it.area.top < a.bottom && it.area.bottom > a.top }
        // Straight on, or around the corner.
        val ahead = GAP * size + depth / 2
        val places = mutableListOf(area(e.at.x + e.dx * ahead, e.at.y + e.dy * ahead, e.dx))
        if (!e.isDouble) for (way in listOf(1, -1)) {
            val side = way * (size / 2 + ahead)
            places.add(area(e.at.x - e.dx * size / 2 + e.dy * side, e.at.y - e.dy * size / 2 + e.dx * side, e.dy))
        }
        return places.firstOrNull(::isFree) ?: run {
            // No idea: the half that it must touch.
            val x = e.at.x - e.dx * size / 2
            val y = e.at.y - e.dy * size / 2
            Area((x - size / 2).roundToInt(), (y - size / 2).roundToInt(), (x + size / 2).roundToInt(), (y + size / 2).roundToInt())
        }
    }

    enum class Side { LEFT, RIGHT, TOP, BOTTOM }

    /** Which one of the ends it is, in a word; null when that is not clear. */
    fun side(end: Int, spinner: Int?): Side? {
        val all = (0..3).filter { it < 2 || ends[it] != null || spinner != null }.associateWith { end(it, spinner) ?: return null }
        val at = all.getValue(end).at
        val others = all.filterKeys { it != end }.values.map { it.at }
        // By how much it is further on that side than all the other ones.
        val gaps = mapOf(
            Side.LEFT to others.minOf { it.x - at.x }, Side.RIGHT to others.minOf { at.x - it.x },
            Side.TOP to others.minOf { it.y - at.y }, Side.BOTTOM to others.minOf { at.y - it.y }
        )
        return gaps.maxByOrNull { it.value }!!.takeIf { it.value > 0.7f * tiles[0].thickness }?.key
    }

    private companion object {
        /** Of a tile, and between two of them, compared with how thick they are. */
        const val LENGTH = 2.17f
        const val GAP = 0.13f
    }
}

/** What a picture of the game says. */
class DominoSight(
    val board: DominoBoard,
    val hand: List<DominoTile>,
    /** The ones of my hand that the game lets me play. */
    val bright: Int,
    val line: DominoLine,
    /** How many tiles the other player has, as far as they show; -1 when they could not be counted. */
    val theirs: Int,
    /** How many can be drawn, or -1. */
    val boneyard: Int,
    /** Mine, theirs, and what it takes to win; null when they could not be read. */
    val scores: List<Int>?
) {
    val mask = hand.fold(0) { m, t -> m or (1 shl t.number) }

    /** Whether everything that was seen can be true, and nothing is missing. */
    val isWhole: Boolean
        get() {
            val seen = hand.size + line.tiles.size
            if (theirs < 1 || boneyard < 0 || Integer.bitCount(mask or line.mask) != seen) return false
            return seen + theirs + boneyard == Domino.TILES || boneyard == 0 && seen + theirs == 2 * Domino.HAND
        }

    /**
     * With more than eight tiles, those of the other player may not all show, and on another phone
     * none at all: the same picture with as many as there must be, or null when that is not the problem.
     */
    fun withAllTiles(): DominoSight? {
        val seen = hand.size + line.tiles.size
        val all = (if (boneyard > 0 || seen >= 2 * Domino.HAND) Domino.TILES else 2 * Domino.HAND) - seen - boneyard
        if (boneyard < 0 || theirs in 1..8 || all <= 8 && theirs > 0) return null
        return DominoSight(board, hand, bright, line, all, boneyard, scores).takeIf { it.isWhole }
    }

    /** Whether [other] shows the same moment of the game. */
    fun isLike(other: DominoSight) = mask == other.mask && line.mask == other.line.mask && theirs == other.theirs && boneyard == other.boneyard && scores == other.scores
}

/** Reads a game of dominoes. */
object DominoDetector {
    /** Finds the board by the time that is left, in any size of picture. */
    fun findBoard(f: Frame): DominoBoard? {
        val unit = f.width / 720f
        val x = (74 * unit).toInt()
        val from = (0.1f * f.height).toInt()
        val to = (0.8f * f.height).toInt()
        val longest = (2 * DominoBoard.BAR * unit).toInt()
        for (y in from until to) {
            val seen = f.at(x, y)
            if (saturation(seen) < 0.4f || brightness(seen) < 0.55f) continue
            var start = y
            while (start > from && y - start < longest && f.at(x, start - 1).near(seen, BLUR)) start--
            var end = y + 1
            while (end < to && end - y < longest && f.at(x, end).near(seen, BLUR)) end++
            // The edges can be blurred by one pixel on each side.
            val height = (end - start) / unit
            if (height <= DominoBoard.BAR - 5 || height >= DominoBoard.BAR + 3) continue
            val middle = (start + end) / 2
            val c = f.at(x, middle)
            if (isBar(f, middle, c, unit)) for (isMine in listOf(true, false)) {
                val top = if (isMine) middle + (DominoBoard.BAR / 2 - DominoBoard.SIZE) * unit else middle - DominoBoard.BAR / 2 * unit
                val other = if (isMine) top + DominoBoard.BAR / 2 * unit else top + (DominoBoard.SIZE - DominoBoard.BAR / 2) * unit
                if (isEmptyBar(f, other, unit, if (isMine) 1 else -1)) return DominoBoard(top, unit, isMine, c)
            }
        }
        return null
    }

    /** One color from the left edge of the board, until something darker where the time is gone. */
    private fun isBar(f: Frame, y: Int, c: Int, unit: Float): Boolean {
        for (x in 62..82 step 4) if (!f.at((x * unit).toInt(), y).near(c, BLUR)) return false
        // Nothing of it outside the board.
        if (f.at((40 * unit).toInt(), y).near(c, 90)) return false
        var x = (82 * unit).toInt()
        while (x < 660 * unit && f.at(x, y).near(c, BLUR)) x++
        val after = x + (10 * unit).toInt() + 1
        if (after >= 655 * unit) return true
        val rest = f.at(maxOf(after, (650 * unit).toInt()), y)
        if (rest.near(c, 90)) return false
        for (at in after until (655 * unit).toInt()) if (!f.at(at, y).near(rest, BLUR)) return false
        return true
    }

    /** Whether it is still my turn on a board found before, even when something is drawn over a part of it. */
    fun isStillMyTurn(f: Frame, board: DominoBoard): Boolean {
        val x = (68 * board.unit).toInt()
        val half = DominoBoard.BAR / 2 * board.unit
        val mine = f.at(x, (board.bottom - half).toInt())
        return mine.near(board.color, 90) && !f.at(x, (board.top + half).toInt()).near(mine, 90)
    }

    /** A bit darker than what is next to it, all along. @param inside where the middle of the board is */
    private fun isEmptyBar(f: Frame, y: Float, unit: Float, inside: Int): Boolean {
        if (y < 0 || y >= f.height) return false
        var good = 0
        var all = 0
        for (x in 80..640 step 20) {
            val bar = f.at((x * unit).toInt(), y.toInt())
            val next = f.at((x * unit).toInt(), (y + inside * 13 * unit).toInt())
            val gap = light(next) - light(bar)
            if (gap in 10..200 && bar.near(f.at((80 * unit).toInt(), y.toInt()), 45)) good++
            all++
        }
        return good > 0.85f * all
    }

    private fun light(c: Int) = c.red + c.green + c.blue

    /**
     * @param f with every pixel of the screen
     * @return null when a part of it makes no sense, for instance while a tile moves
     */
    fun read(f: Frame, board: DominoBoard): DominoSight? {
        val u = board.unit
        val boneyard = Parallel.start { readBoneyard(f, board) }
        val scores = Parallel.start { readScores(f, board) }
        val hand = readHand(f, board)
        if (hand.isEmpty()) return null
        // Those that cannot be played are darker.
        val color = hand.maxByOrNull { light(it.color) }!!.color
        val inside = Area(
            (DominoBoard.LEFT * u).toInt(), (board.top + DominoBoard.BAR * u).toInt(), (DominoBoard.RIGHT * u).toInt(), (board.bottom - DominoBoard.BAR * u).toInt()
        )
        // All of my tiles may be dark.
        val colors = listOf(color, argb((color.red / DIM).toInt().coerceAtMost(255), (color.green / DIM).toInt().coerceAtMost(255), (color.blue / DIM).toInt().coerceAtMost(255)))
        var tiles = emptyList<DominoTile>()
        for (c in colors.distinct().reversed()) {
            tiles = findTiles(f, inside, c, 0.2f * 60 * u, strict = true) ?: return null
            if (tiles.isNotEmpty()) break
        }
        val line = connect(tiles) ?: return null
        val full = tiles.firstOrNull()?.color ?: color
        val bright = hand.filter { it.color.near(full, 90) }.fold(0) { m, t -> m or (1 shl t.number) }
        return DominoSight(board, hand, bright, line, countTheirs(f, board), boneyard.value, scores.value)
    }

    /** The tiles in my hand, from left to right and row by row. */
    fun readHand(f: Frame, board: DominoBoard): List<DominoTile> {
        val u = board.unit
        // They are further from the board on a longer screen.
        val area = Area(0, (board.bottom + 20 * u).toInt(), f.width, minOf((board.bottom + 405 * u).toInt(), f.height))
        if (area.height < 40 * u) return emptyList()
        // The most common colors there: one of them is the background, the other ones those of the tiles.
        val counts = IntArray(4096)
        val sums = IntArray(3 * counts.size)
        for (y in area.top until area.bottom) for (x in area.left until area.right) {
            val c = f.pixels[y * f.width + x]
            val bin = (c.red shr 4 shl 8) or (c.green shr 4 shl 4) or (c.blue shr 4)
            counts[bin]++
            sums[3 * bin] += c.red
            sums[3 * bin + 1] += c.green
            sums[3 * bin + 2] += c.blue
        }
        val colors = ArrayList<Int>()
        // In a video each of them is spread over many shades.
        for (bin in counts.indices.filter { counts[it] >= 300 * u * u }.sortedByDescending { counts[it] }) {
            if (colors.size == MOST_COLORS) break
            val n = counts[bin]
            val c = argb(sums[3 * bin] / n, sums[3 * bin + 1] / n, sums[3 * bin + 2] / n)
            if (colors.none { it.near(c, 90) }) colors.add(c)
        }
        val tiles = Parallel.map(colors.size) { findTiles(f, area, colors[it], 30 * u, strict = false).orEmpty() }.flatten()
        // Those that can be played are a bit higher than the other ones of their row.
        val rows = ArrayList<ArrayList<DominoTile>>()
        for (t in tiles.sortedBy { it.area.top }) {
            if (rows.isEmpty() || t.area.top > rows.last()[0].area.top + 0.6f * t.area.height) rows.add(ArrayList())
            rows.last().add(t)
        }
        return rows.flatMap { row -> row.sortedBy { it.area.left } }
    }

    /**
     * The tiles of this color.
     * @param least how thick they are at least
     * @return null if something else has this color, when that is [strict]
     */
    private fun findTiles(f: Frame, area: Area, color: Int, least: Float, strict: Boolean): List<DominoTile>? {
        val w = area.width
        val mask = BooleanArray(w * area.height) { f.pixels[(area.top + it / w) * f.width + area.left + it % w].near(color, 70) }
        val tiles = ArrayList<DominoTile>()
        for (part in joinHalves(Grid.blobs(mask, w, area.height, (0.6f * least * least).toInt()).filter { it.fill > 0.6f || strict }.map { Area(it.minX, it.minY, it.maxX + 1, it.maxY + 1) })) {
            val thickness = minOf(part.width, part.height)
            val length = maxOf(part.width, part.height)
            val isTile = thickness >= least && length > 2 * thickness && length < 2.4f * thickness
            val tile = if (isTile) readTile(f, Area(area.left + part.left, area.top + part.top, area.left + part.right, area.top + part.bottom), color) else null
            if (tile != null) tiles.add(tile) else if (strict) return null
        }
        return tiles
    }

    /** The line in the middle of a small tile can cut it in two. */
    private fun joinHalves(parts: List<Area>): List<Area> {
        val left = parts.toMutableList()
        val joined = ArrayList<Area>()
        while (left.isNotEmpty()) {
            val a = left.removeAt(left.size - 1)
            val size = maxOf(a.width, a.height)
            val other = if (size > 1.3f * minOf(a.width, a.height)) null else left.firstOrNull { b ->
                val near = 0.12f * size
                abs(a.width - b.width) <= near && abs(a.height - b.height) <= near && (
                    abs(a.left - b.left) <= near / 2 && maxOf(a.top, b.top) - minOf(a.bottom, b.bottom) in 0..near.toInt() ||
                        abs(a.top - b.top) <= near / 2 && maxOf(a.left, b.left) - minOf(a.right, b.right) in 0..near.toInt()
                    )
            }
            if (other != null) left.remove(other)
            joined.add(if (other == null) a else Area(minOf(a.left, other.left), minOf(a.top, other.top), maxOf(a.right, other.right), maxOf(a.bottom, other.bottom)))
        }
        return joined
    }

    /** Looks for pips where they can be: three rows of three in each half. */
    private fun readTile(f: Frame, area: Area, color: Int): DominoTile? {
        val blank = DominoTile(area, 0, 0, color)
        val size = blank.thickness
        val values = IntArray(2)
        for (half in 0..1) {
            val center = blank.half(half == 1)
            var pips = 0
            for (i in 0 until 9) {
                // Along the tile, then across it.
                val along = (i / 3 - 1) * PIP * size
                val across = (i % 3 - 1) * PIP * size
                val at = if (blank.isWide) Pt(center.x + along, center.y + across) else Pt(center.x + across, center.y + along)
                val share = ink(f, at, 0.05f * size, color)
                if (share > 0.75f) pips = pips or (1 shl i) else if (share > 0.35f) return null
            }
            values[half] = PIPS.indexOfFirst { pips in it }
            if (values[half] < 0) return null
        }
        return DominoTile(area, values[0], values[1], color)
    }

    /** How different from the tile it is around a point, from 0 to 1. */
    private fun ink(f: Frame, at: Pt, radius: Float, color: Int): Float {
        var sum = 0f
        var n = 0
        val reach = maxOf(radius, 1f)
        for (y in (at.y - reach).roundToInt() until (at.y + reach).roundToInt()) for (x in (at.x - reach).roundToInt() until (at.x + reach).roundToInt()) {
            val c = f.at(x, y)
            sum += minOf(1f, (abs(c.red - color.red) + abs(c.green - color.green) + abs(c.blue - color.blue)) / (0.8f * light(color)))
            n++
        }
        return sum / n
    }

    /** One side of a tile where another one can touch it. @param slot 0 and 1: its ends; 2 and 3: the middle of its long sides */
    internal class Joint(val tile: Int, val slot: Int, val at: Pt, val dx: Int, val dy: Int, val value: Int)

    internal fun joints(i: Int, t: DominoTile): List<Joint> {
        val a = t.area
        val left = Triple(Pt(a.left.toFloat(), t.center.y), -1, 0)
        val right = Triple(Pt(a.right.toFloat(), t.center.y), 1, 0)
        val above = Triple(Pt(t.center.x, a.top.toFloat()), 0, -1)
        val below = Triple(Pt(t.center.x, a.bottom.toFloat()), 0, 1)
        val sides = if (t.isWide) listOf(left, right, above, below) else listOf(above, below, left, right)
        return sides.mapIndexed { slot, (at, dx, dy) -> Joint(i, slot, at, dx, dy, if (slot == 1) t.second else t.first) }
    }

    /**
     * Finds which tiles go together: a tile always touches the next one with one of its ends. That
     * one is in the same direction, or across, and then touched in its middle if it is a double, or
     * at one of its ends where the line turns.
     */
    internal fun connect(tiles: List<DominoTile>): DominoLine? {
        if (tiles.isEmpty()) return DominoLine(tiles, listOf(null, null, null, null), null, false)
        if (Integer.bitCount(tiles.fold(0) { m, t -> m or (1 shl t.number) }) != tiles.size) return null
        val joints = tiles.mapIndexed { i, t -> joints(i, t) }
        /** For each slot of each tile, the tile that is there. */
        val links = Array(tiles.size) { IntArray(4) { -1 } }
        for (i in tiles.indices) for (j in joints[i].take(2)) {
            val t = tiles[i].thickness
            for (k in tiles.indices) {
                if (k == i) continue
                val o = tiles[k]
                val reach = 0.28f * t
                val x = j.at.x + j.dx * reach
                val y = j.at.y + j.dy * reach
                if (x < o.area.left || x > o.area.right || y < o.area.top || y > o.area.bottom) continue
                // It starts where this one stops.
                val facing = if (j.dx != 0) (if (j.dx > 0) o.area.left - j.at.x else j.at.x - o.area.right) else if (j.dy > 0) o.area.top - j.at.y else j.at.y - o.area.bottom
                if (facing < -0.1f * t) return null
                val isAligned = o.isWide == (j.dx != 0)
                val aside = if (o.isWide) x - o.center.x else y - o.center.y
                val slot = when {
                    isAligned -> if (abs(if (o.isWide) y - o.center.y else x - o.center.x) > 0.25f * t) return null else if (aside < 0) 0 else 1
                    abs(aside) < 0.2f * t && o.isDouble -> if (j.dx + j.dy > 0) 2 else 3
                    abs(abs(aside) - 0.55f * t) < 0.2f * t -> if (aside < 0) 0 else 1
                    else -> continue
                }
                if (joints[k][slot].value != j.value) continue
                // Seen from both sides when both touch with their ends.
                if (links[i][j.slot] == k && links[k][slot] == i) continue
                if (links[i][j.slot] != -1 || links[k][slot] != -1) return null
                links[i][j.slot] = k
                links[k][slot] = i
            }
        }
        val isCross = BooleanArray(tiles.size) { tiles[it].isDouble && links[it].count { l -> l >= 0 } > 2 }
        for (i in tiles.indices) {
            val used = links[i].count { it >= 0 }
            if (used > 2 && !isCross[i] || used == 0 && tiles.size > 1) return null
            // Across the line or along it, but not both, unless it is the spinner.
            if (used == 2 && tiles[i].isDouble && (links[i][0] >= 0 || links[i][1] >= 0) != (links[i][0] >= 0 && links[i][1] >= 0)) return null
        }
        if (isCross.count { it } > 1) return null
        // Everything must hold together, without going round.
        if (links.sumOf { l -> l.count { it >= 0 } } != 2 * (tiles.size - 1)) return null
        val reached = HashSet<Int>()
        fun walk(i: Int) { if (reached.add(i)) for (k in links[i]) if (k >= 0) walk(k) }
        walk(0)
        if (reached.size != tiles.size) return null

        val doubles = tiles.indices.filter { tiles[it].isDouble }
        val cross = isCross.indexOf(true)
        fun open(i: Int, slot: Int) = joints[i][slot].let { DominoEnd(it.value, tiles[i].isDouble, it.at, it.dx, it.dy) }
        /** What is at the end of the branch that leaves [i] from there. */
        fun end(i: Int, slot: Int): DominoEnd {
            var from = i
            var at = links[i][slot]
            if (at < 0) return open(i, slot)
            while (true) {
                val back = links[at].indexOf(from)
                val out = if (tiles[at].isDouble && back >= 2) 5 - back else 1 - back
                if (links[at][out] < 0) return open(at, out)
                from = at
                at = links[at][out]
            }
        }
        if (cross >= 0) return DominoLine(tiles, listOf(end(cross, 2), end(cross, 3), end(cross, 0), end(cross, 1)), tiles[cross].number, true)
        // From any tile, both ways.
        val first = tiles[0]
        val isAcross = first.isDouble && links[0][0] < 0 && links[0][1] < 0
        val ends = if (isAcross) listOf(end(0, 2), end(0, 3)) else listOf(end(0, 0), end(0, 1))
        return DominoLine(tiles, ends + listOf(null, null), doubles.singleOrNull()?.let { tiles[it].number }, false)
    }

    /** The back of their tiles at the top of the game, separated by dark lines; -1 when they are not clear. */
    private fun countTheirs(f: Frame, board: DominoBoard): Int {
        val u = board.unit
        val counts = listOf(16, 26, 34).map { y -> segments(f.width, u) { f.at(it, (y * u).toInt()) } }
        if (counts.distinct().size == 1 && counts[0] > 0) return counts[0]
        // Something else can be above the game, when this is the screen of another phone.
        var count = 0
        var rows = 0
        for (y in 0 until (board.top - 140 * u).toInt() step maxOf(1, (4 * u).toInt())) {
            val sizes = ArrayList<Int>()
            segments(f.width, u, sizes) { f.at(it, y) }
            val isRow = sizes.isNotEmpty() && sizes.all { it in (46 * u).toInt()..(76 * u).toInt() } && sizes.max() - sizes.min() <= 8 * u
            if (isRow && sizes.size == count) rows++ else {
                count = if (isRow) sizes.size else 0
                rows = count.coerceAtMost(1)
            }
            if (rows >= 7) return count
        }
        return if (counts.distinct().size == 1) 0 else -1
    }

    /** What can be drawn: written under the board, and a column of tiles on its right. */
    private fun readBoneyard(f: Frame, board: DominoBoard): Int {
        val u = board.unit
        val from = (board.top - 30 * u).toInt().coerceAtLeast(0)
        val seen = segments((board.bottom + 60 * u).toInt().coerceAtMost(f.height) - from, u) { f.at((708 * u).toInt(), from + it) }
        fun number(top: Int): Int? {
            val area = Area((300 * u).toInt(), (board.bottom + top * u).toInt(), (716 * u).toInt(), (board.bottom + 146 * u).toInt())
            return NumberReader.read(f, area, 22 * u, OpenSans.BOLD, letters(f, area)).lastOrNull()?.value
        }
        // On a shorter screen it is closer to the board.
        val written = number(104) ?: number(4)
        return when {
            // A tile may be on its way.
            written != null -> if (written == seen || seen == 0 || written > 14) written else -1
            else -> if (seen == 0) 0 else -1
        }
    }

    /** How many tiles there are in a row, lighter than what is before the first one. */
    private fun segments(length: Int, u: Float, sizes: MutableList<Int>? = null, color: (Int) -> Int): Int {
        val least = light(color(0)) + 130
        var count = 0
        var size = 0
        for (i in 0..length) {
            if (i < length && light(color(i)) > least) size++
            else {
                if (size > 12 * u) {
                    count++
                    sizes?.add(size)
                }
                size = 0
            }
        }
        return count
    }

    /** White letters, on a background that may change a bit. */
    private fun letters(f: Frame, area: Area): Shade {
        val lights = ArrayList<Int>()
        for (y in area.top until minOf(area.bottom, f.height) step 3) for (x in area.left until area.right step 3) lights.add(darkest(f.at(x, y)))
        lights.sort()
        val back = lights.getOrElse(lights.size / 2) { 0 }.coerceAtMost(200)
        return Shade { ((darkest(it) - back) / (250f - back)).coerceIn(0f, 1f) }
    }

    private fun darkest(c: Int) = minOf(c.red, c.green, c.blue)

    private fun readScores(f: Frame, board: DominoBoard): List<Int>? {
        val u = board.unit
        // On a shorter screen both are closer to the board.
        val mine = (466 downTo 326 step 20).firstNotNullOfOrNull { readScore(f, board.bottom + it * u, u) } ?: return null
        val theirs = (188 downTo 88 step 20).firstNotNullOfOrNull { readScore(f, board.top - it * u, u) } ?: return null
        return if (mine.second == theirs.second) listOf(mine.first, theirs.first, mine.second) else null
    }

    /** Something like "0/50". */
    private fun readScore(f: Frame, y: Float, u: Float): Pair<Int, Int>? {
        val area = Area((410 * u).toInt(), (y - 30 * u).toInt().coerceAtLeast(0), (632 * u).toInt(), (y + 30 * u).toInt().coerceAtMost(f.height))
        if (area.height < 40 * u) return null
        val ink = letters(f, area)
        val text = Ink(area.width, area.height, FloatArray(area.width * area.height) { ink.of(f.pixels[(area.top + it / area.width) * f.width + area.left + it % area.width]) })
        val tall = text.shapes.filter { it.height > 28 * u && it.height < 46 * u && it.width < 40 * u }.sortedBy { it.x0 }
        val slash = tall.indexOfFirst { text.isSlash(it) }
        if (slash < 1) return null
        fun number(shapes: List<Ink.Shape>): Int? {
            if (shapes.size !in 1..3) return null
            for (s in shapes) text.recognize(s, DIGITS)
            return if (shapes.any { it.character < 0 }) null else shapes.fold(0) { n, s -> 10 * n + s.character }
        }
        val goal = number(tall.drop(slash + 1))?.takeIf { it in GOALS } ?: return null
        return (number(tall.take(slash)) ?: return null) to goal
    }

    /** How different the same color can look from one pixel to the next in a video. */
    private const val BLUR = 64
    private const val MOST_COLORS = 6
    /** How much darker a tile is when it cannot be played. */
    private const val DIM = 0.627f
    /** Between two pips, compared with the thickness of a tile. */
    private const val PIP = 0.293f
    private val GOALS = listOf(20, 50, 100)
    private val DIGITS = OpenSans.BOLD.take(10)

    /** Where the pips of each value are, either way. */
    private val PIPS: List<Set<Int>> = listOf(
        setOf(0), setOf(0b000010000), setOf(0b100000001, 0b001000100), setOf(0b100010001, 0b001010100),
        setOf(0b101000101), setOf(0b101010101), setOf(0b101101101, 0b111000111)
    )
}
