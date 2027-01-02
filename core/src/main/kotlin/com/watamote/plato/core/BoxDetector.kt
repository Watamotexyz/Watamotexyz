package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Where a dots and boxes board is on screen.
 * @param columns boxes, not dots
 * @param left of the first dot, like [top]
 * @param pitch distance between two dots
 */
data class BoxGrid(val columns: Int, val rows: Int, val left: Float, val top: Float, val pitch: Float) {
    val layout = BoxLayout(columns, rows)
    val bottom get() = top + rows * pitch

    fun dot(column: Int, row: Int) = Pt(left + column * pitch, top + row * pitch)

    /** The two dots that a line of [layout] joins. */
    fun ends(line: Int): Pair<Pt, Pt> {
        val c = layout.column(line)
        val r = layout.row(line)
        return dot(c, r) to if (layout.isHorizontal(line)) dot(c + 1, r) else dot(c, r + 1)
    }
}

/**
 * @param drawn lines of the [BoxLayout] that are there
 * @param lead my boxes minus those of the other player
 */
data class BoxBoard(val drawn: Set<Int>, val lead: Int)

/** How many boxes each player has, as the header says. */
class BoxScores(val mine: Int, val theirs: Int)

/**
 * @param isSure false while something moves over the board, or when a line is hard to tell from what
 * is behind it: another look may say better
 */
class BoxReading(val board: BoxBoard, val isSure: Boolean)

object BoxDetector {
    /**
     * Dots evenly spread over the width of the screen. A skin can change what they look like, and
     * what is behind them.
     * @param known where the board was the last time: that is much faster to check
     */
    fun findGrid(f: Frame, known: BoxGrid? = null): BoxGrid? {
        if (known != null && areDots(f, known)) return known
        // Pieces on a chessboard are alike too.
        return (biggest(f, ::roundDots) ?: biggest(f, ::alikeDots))?.takeIf { ChessDetector.find(f) == null }
    }

    /** @param find gives the height of rows of dots, the number of dots in a row being known */
    private fun biggest(f: Frame, find: (Frame, dots: Int) -> List<Float>): BoxGrid? {
        var best: BoxGrid? = null
        for (dots in 3..10) {
            var bottom = 0f
            for (y in find(f, dots)) {
                if (y < bottom) continue // that row is already in the last one
                val grid = grow(f, dots, y)?.let { center(f, it) } ?: continue
                bottom = grid.bottom + grid.pitch / 2
                if (best == null || grid.layout.boxes > best.layout.boxes) best = grid
            }
        }
        return best
    }

    /** The whole board, from one of its rows. */
    private fun grow(f: Frame, dots: Int, y: Float): BoxGrid? {
        val pitch = f.width / dots.toFloat()
        val usual = usual(IntArray(dots) { spot(f, (it + 0.5f) * pitch, y, pitch * 0.07f) })
        if (dotsIn(f, dots, y, usual) < dots - 1) return null
        var top = y
        while (dotsIn(f, dots, top - pitch, usual) >= dots - 1) top -= pitch
        var rows = ((y - top) / pitch).roundToInt()
        while (dotsIn(f, dots, top + (rows + 1) * pitch, usual) >= dots - 1) rows++
        return if (rows in 2..12) BoxGrid(dots - 1, rows, pitch / 2, top, pitch) else null
    }

    /** Moves the board up or down a little: dots look the same upside down. Null when these are not dots. */
    private fun center(f: Frame, g: BoxGrid): BoxGrid? {
        val reach = (g.pitch * 0.22f).toInt()
        fun difference(y0: Float): Float {
            var sum = 0f
            for (r in 0..g.rows) for (c in 0..g.columns) {
                var gap = 0
                for (aside in floatArrayOf(-0.09f, 0f, 0.09f)) for (d in 0 until reach) {
                    val x = (g.left + (c + aside) * g.pitch).toInt()
                    val y = y0 + r * g.pitch
                    gap += gap(f.at(x, floor(y + d + 0.5f).toInt()), f.at(x, floor(y - d - 0.5f).toInt()))
                }
                sum += minOf(gap / (3f * reach), 60f)
            }
            return sum / ((g.rows + 1) * (g.columns + 1))
        }
        val base = (g.top * 2).roundToInt()
        return (-reach * 2..reach * 2).map { BoxGrid(g.columns, g.rows, g.left, (base + it) / 2f, g.pitch) }
            .filter { areDots(f, it) }.minByOrNull { difference(it.top) + 0.02f * abs(it.top - g.top) }
    }

    /** Are there still dots, all alike, where they were before? */
    private fun areDots(f: Frame, g: BoxGrid): Boolean {
        val dots = g.columns + 1
        val usual = usual(IntArray(dots * (g.rows + 1)) { i -> g.dot(i % dots, i / dots).let { spot(f, it.x, it.y, g.pitch * 0.07f) } })
        return (0..g.rows).sumOf { dotsIn(f, dots, g.top + it * g.pitch, usual) } >= dots * (g.rows + 1) * 0.85f
    }

    /** How many dots of this color there are at this height, with something else around them. */
    private fun dotsIn(f: Frame, dots: Int, y: Float, color: Int): Int {
        val pitch = f.width / dots.toFloat()
        if (y < pitch * 0.2f || y > f.height - pitch * 0.2f) return 0
        return (0 until dots).count { c ->
            val x = (c + 0.5f) * pitch
            val aside = x + if (c == 0) 0.3f * pitch else -0.3f * pitch
            spot(f, x, y, pitch * 0.07f).near(color, 60) &&
                (!spot(f, aside, y - 0.3f * pitch, pitch * 0.05f).near(color, 60) || !spot(f, aside, y + 0.3f * pitch, pitch * 0.05f).near(color, 60))
        }
    }

    /** The usual dots: disks of one color. Something may hide one of them, not two. */
    private fun roundDots(f: Frame, dots: Int): List<Float> {
        val pitch = f.width / dots.toFloat()
        val rows = ArrayList<Float>()
        var start = -1
        for (y in 0..f.height) {
            var hidden = 0
            if (y < f.height) for (c in 0 until dots) {
                if (hidden < 2 && roundness(f, pitch * (c + 0.5f), y + 0.5f, pitch) < FULL_CIRCLE) hidden++
            }
            if (y < f.height && hidden < 2) {
                if (start < 0) start = y
            } else if (start >= 0) {
                rows.add((start + y) / 2f)
                start = -1
            }
        }
        return rows
    }

    /** How complete the circle is around the dot that would be in ([x], [y]), out of [DIRECTIONS]. */
    private fun roundness(f: Frame, x: Float, y: Float, pitch: Float): Int {
        var edges = 0
        for (i in 0 until DIRECTIONS) {
            val dx = pitch * DOT * COS[i]
            val dy = pitch * DOT * SIN[i]
            val inside = f.at((x + dx * 0.78f).toInt(), (y + dy * 0.78f).toInt())
            val outside = f.at((x + dx * 1.22f).toInt(), (y + dy * 1.22f).toInt())
            if (!inside.near(outside, 40)) edges++ else if (i - edges > DIRECTIONS - FULL_CIRCLE) break
        }
        return edges
    }

    /** Any other dots: the same spot of color again and again, and something else between them. */
    private fun alikeDots(f: Frame, dots: Int): List<Float> {
        if (dots < 4) return emptyList() // three spots can be alike by chance
        val pitch = f.width / dots.toFloat()
        val rows = ArrayList<Float>()
        val colors = IntArray(dots)
        fun row(y: Int): Int? {
            for (c in 0 until dots) colors[c] = spot(f, pitch * (c + 0.5f), y + 0.5f, pitch * 0.07f)
            val usual = usual(colors)
            if (colors.count { it.near(usual, 60) } < dots - 1) return null
            return usual.takeIf { (0..dots).count { c -> !spot(f, pitch * c, y + 0.5f, pitch * 0.07f).near(usual, 60) } >= dots }
        }
        var y = 0
        while (y < f.height) {
            val start = y
            val color = row(y++) ?: continue
            while (y < f.height && row(y)?.near(color, 90) == true) y++
            if (y - start in (pitch * 0.1f).toInt()..(pitch * 0.62f).toInt()) rows.add((start + y) / 2f)
        }
        return rows
    }

    private fun usual(colors: IntArray) = colors.maxByOrNull { a -> colors.count { it.near(a, 60) } }!!

    /** Average of five points around ([x], [y]). */
    private fun spot(f: Frame, x: Float, y: Float, reach: Float): Int {
        var r = 0
        var g = 0
        var b = 0
        for (i in 0..4) {
            val dx = if (i == 1) reach else if (i == 2) -reach else 0f
            val dy = if (i == 3) reach else if (i == 4) -reach else 0f
            val c = f.at((x + dx).toInt(), (y + dy).toInt())
            r += c.red
            g += c.green
            b += c.blue
        }
        return argb(r / 5, g / 5, b / 5)
    }

    // --- Lines and boxes ---

    /**
     * Tells which lines are drawn. Each one is judged by itself, by how it stands out on both sides;
     * then all of it has to make sense: a box is filled when its four lines are there, and only then.
     * @param turn tells which side of the header is mine; each player's color is shown there.
     */
    fun read(f: Frame, g: BoxGrid, turn: Turn): BoxReading {
        val (myDisk, theirDisk) = disks(turn, f.width.toFloat())
        val mine = playerColor(f, myDisk, turn.y)
        val theirs = playerColor(f, theirDisk, turn.y)
        val lines = Lines(f, g, listOfNotNull(mine, theirs))
        val drawn = lines.solve()

        var lead = 0
        if (mine != null && theirs != null) for (box in 0 until g.layout.boxes) {
            if (!drawn.isClosed(g, box)) continue
            val color = lines.middles[box]
            if (saturation(color) > 0.25f && lines.isFilled(box)) lead += hueGap(color, theirs).compareTo(hueGap(color, mine))
        }
        return BoxReading(BoxBoard(drawn.indices.filterTo(HashSet()) { drawn[it] }, lead), lines.isSure(drawn))
    }

    /** Where the scores are in the header: mine, then the other one. */
    private fun disks(turn: Turn, width: Float): Pair<Float, Float> {
        val x = turn.x + if (turn.x > width / 2) 18.25f else -18.25f
        return x to width - x
    }

    /**
     * Reads both scores: that is safer than the colors of the boxes, which a skin can change.
     * @param f the top of the screen with every pixel, [scale] times bigger than where [turn] was found
     */
    fun scores(f: Frame, turn: Turn, scale: Float): BoxScores? {
        fun read(x: Float): Int? {
            val cx = x * scale
            val cy = (turn.y - 33.5f) * scale
            // The color of the disk, above the number.
            val disk = f.at(cx.toInt(), (cy - 7.5f * scale).toInt())
            val area = Area((cx - 11 * scale).toInt(), (cy - 7 * scale).toInt(), (cx + 11 * scale).toInt(), (cy + 7 * scale).toInt())
            val room = gap(disk, WHITE)
            if (room < 90) return null
            val darkest = minOf(disk.red, disk.green, disk.blue) - 20
            return NumberReader.read(f, area, 8.7f * scale, OpenSans.SEMI_BOLD) { c ->
                if (minOf(c.red, c.green, c.blue) < darkest) 0f else (1 - gap(c, WHITE) / room.toFloat()).coerceIn(0f, 1f)
            }.singleOrNull()?.takeIf { !it.isMoney }?.value
        }
        val (mine, theirs) = disks(turn, f.width / scale)
        return BoxScores(read(mine) ?: return null, read(theirs) ?: return null)
    }

    /** How many boxes have their four lines. */
    fun closed(layout: BoxLayout, drawn: Set<Int>) = layout.around.count { lines -> lines.all { it in drawn } }

    private fun BooleanArray.isClosed(g: BoxGrid, box: Int): Boolean {
        for (line in g.layout.around[box]) if (!this[line]) return false
        return true
    }

    /** Looks at the place of a line, or at any other place of the same size. */
    private class Probe(private val f: Frame, private val pitch: Float) {
        /** How much it differs from what is above it or on its left, then from the other side. */
        val contrast = FloatArray(2)
        /** On the side where it stands out the most, for each point of its length. */
        var points = FloatArray(LENGTH)
            private set
        var color = 0
            private set
        private val sides = Array(2) { FloatArray(LENGTH) }
        private val center = FloatArray(3)
        private val aside = FloatArray(3)

        fun look(x: Float, y: Float, isFlat: Boolean) {
            fun add(along: Float, across: Float, to: FloatArray) {
                if (isFlat) f.blend(x + along * pitch, y + across * pitch, to, 0)
                else f.blend(x + across * pitch, y + along * pitch, to, 0)
            }
            val average = FloatArray(3)
            for (i in 0 until LENGTH) {
                val along = (i / (LENGTH - 1f) - 0.5f) * 0.48f
                center.fill(0f)
                for (across in CENTER) add(along, across, center)
                for (k in 0..2) {
                    center[k] /= CENTER.size.toFloat()
                    average[k] += center[k] / LENGTH
                }
                for (s in 0..1) {
                    aside.fill(0f)
                    for (across in SIDE) add(along, if (s == 0) -across else across, aside)
                    var gap = 0f
                    for (k in 0..2) gap += abs(center[k] - aside[k] / SIDE.size)
                    sides[s][i] = gap
                }
            }
            color = argb(average[0].toInt(), average[1].toInt(), average[2].toInt())
            points = sides[if (sides[0].sum() > sides[1].sum()) 0 else 1].copyOf()
            for (s in 0..1) {
                sides[s].sort()
                contrast[s] = sides[s][LENGTH * 7 / 10] // some lines may be dashed
            }
        }
    }

    private class Lines(private val f: Frame, private val g: BoxGrid, players: List<Int>) {
        private val count = g.layout.lines
        private val contrast = Array(2) { FloatArray(count) }
        private val points = arrayOfNulls<FloatArray>(count)
        private val colors = IntArray(count)
        /** Has the color of a player, unlike what is around it. */
        private val expected = BooleanArray(count)
        /** Color in the middle of each box. */
        val middles = IntArray(g.layout.boxes)
        /** How much it differs from an empty board. */
        private val fill = FloatArray(g.layout.boxes)

        /** From this contrast on, there is a line: for the horizontal ones, then for the others. */
        private val limits: FloatArray
        private val fillLimit: Float
        private val fillWeight: Float

        init {
            val probe = Probe(f, g.pitch)
            for (line in 0 until count) {
                val (a, b) = g.ends(line)
                probe.look((a.x + b.x) / 2, (a.y + b.y) / 2, g.layout.isHorizontal(line))
                for (s in 0..1) contrast[s][line] = probe.contrast[s]
                points[line] = probe.points
                colors[line] = probe.color
                expected[line] = strongest(line) > 30 && players.any { gap(probe.color, it) < 45 }
            }
            for (box in middles.indices) {
                val p = g.dot(box % g.columns, box / g.columns)
                middles[box] = mean(f, p.x + g.pitch / 2, p.y + g.pitch / 2, g.pitch * 0.2f, g.pitch * 0.2f)
                // The edges of the screen, next to the board, are never filled.
                val y = p.y + g.pitch / 2
                val left = mean(f, g.left - g.pitch * 0.33f, y, g.pitch * 0.12f, g.pitch * 0.2f)
                val right = mean(f, g.left + (g.columns + 0.33f) * g.pitch, y, g.pitch * 0.12f, g.pitch * 0.2f)
                fill[box] = gap(middles[box], mix(left, right, (box % g.columns + 0.5f) / g.columns)).toFloat()
            }
            // One box is empty at least, or it would not be my turn.
            val lowest = fill.min()
            fillLimit = maxOf(36f, 1.8f * lowest + 20f)
            fillWeight = if (lowest < 30) 1f else 0.3f
            limits = FloatArray(2) { findLimit(isFlat = it == 0, noise(probe, it == 0)) }
        }

        private fun strongest(line: Int) = maxOf(contrast[0][line], contrast[1][line])
        private fun isHalf(line: Int) = points[line]!!.let { it[1] > limit(line) != it[LENGTH - 2] > limit(line) }
        private fun limit(line: Int) = limits[if (g.layout.isHorizontal(line)) 0 else 1]

        /** How much the background alone can look like a line: seen where there never is any. */
        private fun noise(probe: Probe, isFlat: Boolean): Float {
            val seen = ArrayList<Float>()
            fun look(x: Float, y: Float) {
                probe.look(x, y, isFlat)
                seen.add(maxOf(probe.contrast[0], probe.contrast[1]))
            }
            for (box in fill.indices) if (fill[box] < fillLimit) {
                val p = g.dot(box % g.columns, box / g.columns)
                look(p.x + g.pitch / 2, p.y + g.pitch / 2)
            }
            // Above and below the board.
            for (i in 0..2 * g.columns) for (y in listOf(g.top - 0.57f * g.pitch, g.bottom + 0.57f * g.pitch)) look(g.left + i * g.pitch / 2, y)
            seen.sort()
            return seen[seen.size * 3 / 4]
        }

        private fun findLimit(isFlat: Boolean, noise: Float): Float {
            val floor = maxOf(36f, 1.35f * noise + 15f)
            val sorted = (0 until count).filter { g.layout.isHorizontal(it) == isFlat }.map { strongest(it) }.sorted()
            var low = 0f
            for (high in sorted) {
                if (high > floor && (high - low) / (high + low + 25) >= if (low < floor) 0.2f else 0.3f) {
                    return maxOf((low + high) / 2, floor * 0.8f)
                }
                low = high
            }
            // Nothing stands out.
            return maxOf(60f, low * 1.6f)
        }

        fun isFilled(box: Int) = fill[box] > fillLimit

        // --- What makes the most sense ---

        private fun soft(x: Float) = if (x > 12) x else ln(1 + exp(x))

        /** How badly a line explains what is seen of it. */
        private fun cost(line: Int, drawn: BooleanArray): Float {
            var sum = 0f
            val (before, after) = g.layout.beside[line]
            val limit = limit(line)
            for (s in 0..1) {
                val x = (contrast[s][line] - limit) / (limit / 3)
                if (!drawn[line]) sum += soft(x)
                else {
                    val box = if (s == 0) before else after
                    // Next to a closed box it may not stand out at all.
                    if (box < 0 || !drawn.isClosed(g, box)) sum += 2.5f * soft(-x)
                }
            }
            if (expected[line] && !drawn[line]) sum += 4f
            return sum
        }

        private fun boxCost(box: Int, drawn: BooleanArray): Float {
            val filled = 1 / (1 + exp((fillLimit - fill[box]) / (fillLimit / 4)))
            return fillWeight * if (drawn.isClosed(g, box)) 1.5f * (1 - filled) else 3f * filled
        }

        /** Cost of everything that depends on these lines. */
        private fun costAround(lines: IntArray, drawn: BooleanArray): Float {
            val boxes = HashSet<Int>()
            for (line in lines) for (box in g.layout.beside[line].toList()) if (box >= 0) boxes.add(box)
            val touched = HashSet<Int>()
            for (line in lines) touched.add(line)
            for (box in boxes) for (line in g.layout.around[box]) touched.add(line)
            var sum = 0f
            for (line in touched) sum += cost(line, drawn)
            for (box in boxes) sum += boxCost(box, drawn)
            return sum
        }

        /** What is gained by drawing or removing lines. */
        private fun gain(lines: IntArray, drawn: BooleanArray, value: Boolean?): Float {
            val before = BooleanArray(lines.size) { drawn[lines[it]] }
            val old = costAround(lines, drawn)
            for (line in lines) drawn[line] = value ?: !drawn[line]
            val new = costAround(lines, drawn)
            for (i in lines.indices) drawn[lines[i]] = before[i]
            return old - new
        }

        fun solve(): BooleanArray {
            val drawn = BooleanArray(count) { minOf(contrast[0][it], contrast[1][it]) > limit(it) || expected[it] }
            repeat(count) {
                var best = 0.05f
                var change: IntArray? = null
                var value: Boolean? = null
                for (line in 0 until count) {
                    val single = g.layout.single[line]
                    val gain = gain(single, drawn, null)
                    if (gain > best) {
                        best = gain
                        change = single
                        value = null
                    }
                }
                for (box in middles.indices) {
                    if (drawn.isClosed(g, box)) continue
                    val gain = gain(g.layout.around[box], drawn, true)
                    if (gain > best) {
                        best = gain
                        change = g.layout.around[box]
                        value = true
                    }
                }
                val lines = change ?: return drawn
                for (line in lines) drawn[line] = value ?: !drawn[line]
            }
            return drawn
        }

        fun isSure(drawn: BooleanArray): Boolean {
            // Would the opposite explain what is seen almost as well?
            for (line in 0 until count) if (gain(g.layout.single[line], drawn, null) > -1.5f) return false
            // One end of a line is there and not the other: it is being drawn.
            for (line in 0 until count) if (isHalf(line)) return false
            // A box is still being filled. With some skins, none ever is.
            val closed = middles.indices.filter { drawn.isClosed(g, it) }
            return closed.count { isFilled(it) }.let { it == 0 && closed.size != 1 || it == closed.size }
        }
    }

    private fun gap(a: Int, b: Int) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    private fun mix(a: Int, b: Int, t: Float) = argb(
        (a.red + (b.red - a.red) * t).toInt(), (a.green + (b.green - a.green) * t).toInt(), (a.blue + (b.blue - a.blue) * t).toInt()
    )

    private fun mean(f: Frame, x: Float, y: Float, halfWidth: Float, halfHeight: Float): Int {
        val sum = FloatArray(3)
        val nx = (halfWidth * 2).toInt().coerceIn(1, 12)
        val ny = (halfHeight * 2).toInt().coerceIn(1, 12)
        for (i in 0 until nx) for (j in 0 until ny) {
            f.blend(x + ((i + 0.5f) / nx * 2 - 1) * halfWidth, y + ((j + 0.5f) / ny * 2 - 1) * halfHeight, sum, 0)
        }
        return argb((sum[0] / (nx * ny)).toInt(), (sum[1] / (nx * ny)).toInt(), (sum[2] / (nx * ny)).toInt())
    }

    /** The disk with the score, next to the avatar. */
    private fun playerColor(f: Frame, x: Float, turnY: Float) =
        SceneDetector.medianColor(f, x.toInt(), (turnY - 35f).toInt(), 11, minPixels = 60) { saturation(it) > 0.3f }

    private fun hueGap(a: Int, b: Int) = abs(hue(a) - hue(b)).let { minOf(it, 360f - it) }

    private val WHITE = argb(255, 255, 255)
    private const val DIRECTIONS = 16
    private const val FULL_CIRCLE = DIRECTIONS * 7 / 8
    private val COS = FloatArray(DIRECTIONS) { cos(it * 2 * PI / DIRECTIONS).toFloat() }
    private val SIN = FloatArray(DIRECTIONS) { sin(it * 2 * PI / DIRECTIONS).toFloat() }
    /** Radius of a dot, compared with [BoxGrid.pitch]. */
    private const val DOT = 0.2f
    /** Points looked at along each line. */
    private const val LENGTH = 9
    /** Across it, compared with [BoxGrid.pitch]: a line is 0.25 wide. */
    private val CENTER = floatArrayOf(-0.05f, 0f, 0.05f)
    private val SIDE = floatArrayOf(0.165f, 0.2f)
}
