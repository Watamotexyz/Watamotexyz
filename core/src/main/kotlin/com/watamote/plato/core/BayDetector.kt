package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Reads a game of Bubble Bay in a [Frame]. */
object BayDetector {
    /** The frame around the bubbles has this color and nothing else there does. */
    private fun isBorder(c: Int) = c.red > 240 && c.green > 236 && c.blue in 222..246 && c.red - c.blue in 7..26

    /** Which bubble has this color, or 0. They are much brighter than the landscape behind them. */
    private val colors = ThreadLocal.withInitial { ColorMemo { colorOf(it) } }

    private fun colorOf(c: Int): Int {
        val most = maxOf(c.red, c.green, c.blue)
        val range = most - minOf(c.red, c.green, c.blue)
        if (range < 105 || most < 130) return Bay.NONE
        val hue = hue(c)
        // The green ones are less bright than the others.
        if (range < 125 && hue !in 95f..135f) return Bay.NONE
        return when (hue) {
            in 0f..11f, in 346f..360f -> 1
            in 18f..34f -> 2
            in 38f..56f -> 3
            in 95f..135f -> 4
            in 170f..192f -> 5
            in 204f..228f -> 6
            in 262f..292f -> 7
            in 300f..338f -> 8
            else -> Bay.NONE
        }
    }

    /** Where the game is, or null when something else is on the screen. */
    fun find(frame: Frame): BayPlace? {
        val w = frame.width
        val h = frame.height
        val pixels = frame.pixels
        // Most of the height of its two sides can be seen.
        val sides = IntArray(w)
        for (y in h / 4 until h * 3 / 4 step 3) for (x in 0 until w) if (isBorder(pixels[y * w + x])) sides[x]++
        val enough = (h * 3 / 4 - h / 4) / 3 * 4 / 5
        var left = (0 until w / 3).firstOrNull { sides[it] >= enough } ?: return null
        while (left < w / 3 && sides[left] >= enough) left++
        var right = (w - 1 downTo w * 2 / 3).firstOrNull { sides[it] >= enough } ?: return null
        while (right > w * 2 / 3 && sides[right] >= enough) right--
        right++
        val width = right - left
        if (width < w * 0.6f) return null
        fun isRow(y: Int) = (left + width / 8 until right - width / 8 step 2).let { xs -> xs.count { isBorder(pixels[y * w + it]) } > xs.count() * 9 / 10 }
        var top = (h / 2 downTo 1).firstOrNull(::isRow) ?: return null
        top++
        // The dashed line is nearly as white as the border.
        val limit = top + LIMIT * width
        if (top + NEXT * width >= h) return null
        fun whites(y: Int) = (left until right).count { x -> pixels[y * w + x].let { minOf(it.red, it.green, it.blue) > 228 } }
        val lines = (limit - 5).toInt()..(limit + 6).toInt()
        val best = lines.maxOf(::whites)
        if (best < width / 2) return null
        val dashes = lines.filter { whites(it) > best * 4 / 5 }
        val middle = (left + right) / 2f
        return BayPlace(
            left.toFloat(), right.toFloat(), top.toFloat(), (dashes.first() + dashes.last() + 1) / 2f,
            Pt(middle, top + SHOOTER * width), Pt(middle, top + NEXT * width)
        )
    }

    /** What is in the game, or null when the bubbles are not all at their place, or not known yet. */
    fun read(frame: Frame, place: BayPlace): BaySight? {
        val color = bubble(frame, place.shooter.x, place.shooter.y, 24 * place.unit)
        val next = bubble(frame, place.next.x, place.next.y, 16 * place.unit)
        if (color == Bay.NONE) return null
        val seen = Kinds(frame, place)
        // Few things are that bright apart from the bubbles: the dots that show where I aim, and bits of the landscape.
        val usual = fit(seen, place, Bay.USUAL_COLUMNS)
        if (usual == null) {
            // There is nothing left.
            val pitch = place.width / Bay.USUAL_COLUMNS
            val shape = BayShape(Bay.USUAL_COLUMNS, rows(place, place.top + pitch / 2, pitch), true)
            return BaySight(place, shape, List(shape.cells) { Bay.NONE }, place.top + pitch / 2, color, next, seen.hasOther(pitch) { _, _ -> false })
        }
        val sight = usual.sight(seen, place, color, next)
        if (usual.share > ENOUGH_SHARE || sight?.isMoving == false) return sight
        // Bubbles that are not at a usual place: they fly, or they are not as big as usual.
        return OTHER_COLUMNS.asSequence().mapNotNull { fit(seen, place, it) }.filter { it.share > ENOUGH_SHARE }
            .mapNotNull { it.sight(seen, place, color, next) }.firstOrNull { !it.isMoving } ?: sight
    }

    private fun rows(place: BayPlace, first: Float, pitch: Float) = ((place.limit + 0.12f * pitch - pitch / 2 - first) / (pitch * Bay.ROW)).toInt() + 1

    /** The bubble that fills this disc. */
    private fun bubble(frame: Frame, x: Float, y: Float, radius: Float): Int {
        val memo = colors.get()
        val votes = IntArray(Bay.NAMES.size)
        var all = 0
        val r = radius.toInt()
        for (dy in -r..r) for (dx in -r..r) {
            if (dx * dx + dy * dy > radius * radius) continue
            val px = (x + dx).toInt()
            val py = (y + dy).toInt()
            if (px !in 0 until frame.width || py !in 0 until frame.height) continue
            all++
            votes[memo[frame.pixels[py * frame.width + px]]]++
        }
        val best = (1 until votes.size).maxByOrNull { votes[it] }!!
        return if (votes[best] > all * 0.72f) best else Bay.NONE
    }

    /** The color of each pixel between the top and the dashed line. */
    private class Kinds(frame: Frame, place: BayPlace) {
        val left = place.left.toInt()
        val top = place.top.toInt()
        val width = place.width.toInt()
        val height = (place.limit + 0.2f * place.width / 9).toInt() - top
        val kinds = ByteArray(width * height)
        var count = 0

        init {
            val memo = colors.get()
            for (y in 0 until height) {
                val from = (top + y) * frame.width + left
                for (x in 0 until width) {
                    val kind = memo[frame.pixels[from + x]]
                    if (kind == Bay.NONE) continue
                    kinds[y * width + x] = kind.toByte()
                    count++
                }
            }
        }

        fun at(x: Int, y: Int) = if (x in 0 until width && y in 0 until height) kinds[y * width + x].toInt() else Bay.NONE

        /** Whether there is a bubble somewhere else than at a [known] place. */
        inline fun hasOther(pitch: Float, known: (x: Float, y: Float) -> Boolean): Boolean {
            if (count < pitch * pitch / 2) return false
            val edge = (pitch * 0.4f).toInt()
            for (y in edge until height - edge step 3) for (x in edge until width - edge step 3) {
                val kind = at(x, y)
                if (kind == Bay.NONE || at(x + edge / 2, y + edge / 2) != kind) continue
                if (bubble(this, x.toFloat(), y.toFloat(), pitch / 2) != Bay.NONE && !known(x.toFloat(), y.toFloat())) return true
            }
            return false
        }
    }

    /** Points of a bubble, in radiuses. All of them have its color; those near the light spot at the top left are left out. */
    private val inside = (0 until 8).map { it * 45 * Math.PI / 180 }.map { a -> 0.74f * cos(a).toFloat() to 0.74f * sin(a).toFloat() } +
        listOf(0f to 0.3f, 0.3f to 0f, 0f to 0.55f, 0.4f to 0.4f)
    private const val ENOUGH = 10

    /** Bubbles at their place when the first row is at [first] pixels from the top of the kinds. */
    private class Fit(val columns: Int, val first: Float, val isWide: Boolean, val cells: List<IntArray>, val share: Float) {
        /** Whether every bubble holds on the first row: only then can they be there. */
        val isHeld: Boolean by lazy(LazyThreadSafetyMode.NONE) {
            val shape = BayShape(columns, cells.size, isWide)
            val field = BayField(shape, ByteArray(shape.cells) { i -> cells[shape.row(i)].getOrElse(shape.column(i)) { 0 }.toByte() })
            field.isHeld()
        }

        fun sight(seen: Kinds, place: BayPlace, color: Int, next: Int): BaySight? {
            // The rows that are empty at the top are not there: the first one holds the others.
            val skipped = cells.indexOfFirst { row -> row.any { it != Bay.NONE } }
            val pitch = place.width / columns
            val firstRow = place.top + first + skipped * pitch * Bay.ROW
            val shape = BayShape(columns, rows(place, firstRow, pitch), isWide == (skipped % 2 == 0))
            val all = IntArray(shape.cells)
            for (r in skipped until cells.size) for (c in cells[r].indices) {
                if (cells[r][c] == Bay.NONE) continue
                if (!shape.isCell(r - skipped, c)) return null
                all[shape.cell(r - skipped, c)] = cells[r][c]
            }
            val isMoving = !isHeld || seen.hasOther(pitch) { x, y ->
                // Between bubbles of the same color it looks as if there was one more.
                val row = ((y - first) / (pitch * Bay.ROW)).roundToInt()
                (row - 1..row + 1).any { r ->
                    val start = if ((r and 1 == 0) == isWide) 0.5f else 1f
                    val column = (x / pitch - start).roundToInt()
                    r in cells.indices && (column - 1..column + 1).any { c ->
                        cells[r].getOrElse(c) { Bay.NONE } != Bay.NONE && hypot(x - (c + start) * pitch, y - first - r * pitch * Bay.ROW) < 0.75f * pitch
                    }
                }
            }
            return BaySight(place, shape, all.toList(), firstRow, color, next, isMoving)
        }
    }

    private fun fit(seen: Kinds, place: BayPlace, columns: Int): Fit? {
        val pitch = place.width / columns
        val step = pitch * Bay.ROW
        fun look(first: Float, isWide: Boolean): Pair<List<IntArray>, Int> {
            var found = 0
            val cells = List(((seen.height - first) / step).toInt() + 1) { r ->
                val wide = (r and 1 == 0) == isWide
                IntArray(if (wide) columns else columns - 1) { c ->
                    bubble(seen, (c + if (wide) 0.5f else 1f) * pitch, first + r * step, pitch / 2).also { if (it != Bay.NONE) found++ }
                }
            }
            return cells to found
        }
        var most = 0
        val ways = ArrayList<Triple<Float, Boolean, Int>>()
        // The first row is right under the border, unless everything went down a bit.
        for (shift in 0 until step.roundToInt()) for (isWide in listOf(true, false)) {
            val first = pitch / 2 - 2 + shift
            val found = look(first, isWide).second
            ways.add(Triple(first, isWide, found))
            most = maxOf(most, found)
        }
        if (most == 0) return null
        // They move a little all the time: the middle of the places that are as good.
        val isWide = ways.filter { it.third == most }.groupBy { it.second }.maxByOrNull { it.value.size }!!.key
        val good = ways.filter { it.second == isWide && it.third == most }.map { it.first }
        val first = good[good.size / 2].let { middle -> good.filter { abs(it - middle) < step / 2 }.average().toFloat() }
        val (cells, found) = look(first, isWide)
        // Part of the colored pixels that these bubbles explain.
        val share = found * 0.72f * pitch * pitch * (Math.PI / 4).toFloat() / seen.count
        return Fit(columns, first, isWide, cells, share)
    }

    private fun bubble(seen: Kinds, x: Float, y: Float, radius: Float): Int {
        val votes = IntArray(Bay.NAMES.size)
        for ((dx, dy) in inside) votes[seen.at((x + dx * radius).toInt(), (y + dy * radius).toInt())]++
        for (k in 1 until votes.size) if (votes[k] >= ENOUGH) return k
        return Bay.NONE
    }

    private val OTHER_COLUMNS = intArrayOf(8, 10, 11, 7, 12)
    /** Part of what is bright that the bubbles have to explain. */
    private const val ENOUGH_SHARE = 0.6f
    /** Heights under the top of the frame, in widths of it. */
    private const val LIMIT = 1.251f
    private const val SHOOTER = 1.404f
    private const val NEXT = 1.54f
}
