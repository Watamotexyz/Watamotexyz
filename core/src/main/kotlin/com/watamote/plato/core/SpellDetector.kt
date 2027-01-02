package com.watamote.plato.core

import kotlin.math.abs

/** A guess and its colors, see [SpellRules.colors]. */
data class SpellRow(val word: String, val colors: Int)

/**
 * The guesses made in one of the four grids.
 * @param isReady false while letters are being uncovered, or when something hides a part of them
 */
class SpellGrid(val rows: List<SpellRow>, val isReady: Boolean) {
    val isClosed get() = isClosed(rows)

    companion object {
        /** Nobody can play there any more: the word was found, or there are no tries left. */
        fun isClosed(rows: List<SpellRow>) = rows.size == SpellLayout.ROWS || rows.lastOrNull()?.colors == SpellRules.FOUND
    }
}

/** Where the grids are, in pixels of the image. [top] is that of the first row, and [unit] is 1 on a [Frame]. */
class SpellLayout(val top: Float, val unit: Float) {
    private fun left(grid: Int) = if (grid % 2 == 0) 35f else 190f

    fun cell(grid: Int, row: Int, column: Int): Area {
        val x = (left(grid) + column * PITCH) * unit
        val y = top + (row * PITCH + grid / 2 * BELOW) * unit
        return Area(x.toInt(), y.toInt(), (x + SIZE * unit).toInt(), (y + SIZE * unit).toInt())
    }

    /** The frame around a grid. */
    fun panel(grid: Int): Area {
        val x = (left(grid) - 6.8f) * unit
        val y = top + (grid / 2 * BELOW - 31) * unit
        return Area(x.toInt(), y.toInt(), (x + 148 * unit).toInt(), (y + 205 * unit).toInt())
    }

    /** Under the last row of the last grid. */
    val bottom get() = top + (BELOW + 5 * PITCH + SIZE) * unit

    fun scaled(scale: Float) = SpellLayout(top * scale, unit * scale)

    /** The same in an image that starts at this line. */
    fun from(y: Int) = SpellLayout(top - y, unit)

    companion object {
        const val ROWS = 6
        internal const val PITCH = 27.375f
        internal const val SIZE = 25f
        /** From a grid to the one under it. */
        internal const val BELOW = 212.5f
        /** From the last row to where the keys can start. */
        const val BELOW_GRIDS = 8f
    }
}

/** The keys of the game, in pixels of the image. */
class SpellKeyboard(val keys: Map<Char, Area>, val ok: Area?) {
    /** The French one starts with "AZERTY", and only the Spanish one has "Ñ". */
    val language get() = when {
        'Ñ' in keys -> SpellLanguage.SPANISH
        isFrench -> SpellLanguage.FRENCH
        else -> null
    }
    private val isFrench get() = keys['A']?.top == keys['Z']?.top

    /** The same in the whole screen, when it was read from this line. */
    fun below(y: Int) = SpellKeyboard(keys.mapValues { move(it.value, y) }, ok?.let { move(it, y) })

    private fun move(a: Area, y: Int) = Area(a.left, a.top + y, a.right, a.bottom + y)
}

/** Reads the screen of Spelldown: four secret words of five letters, and six guesses for each one. */
object SpellDetector {
    private enum class Cell { EMPTY, GRAY, YELLOW, GREEN, UNKNOWN }

    private fun light(c: Int) = maxOf(c.red, c.green, c.blue)

    private fun gap(a: Int, b: Int) = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

    /** The colors are darker in the grids that are not selected. */
    private fun kind(c: Int) = when {
        light(c) < 50 -> Cell.EMPTY
        c.red - c.blue > 50 && c.red > c.green -> Cell.YELLOW
        c.green - c.red > 45 && c.green > c.blue -> Cell.GREEN
        c.blue - c.red in 12..50 && c.green - c.red in 2..22 && light(c) > 70 -> Cell.GRAY
        else -> Cell.UNKNOWN
    }

    /** Looks at the corners, where there is no letter. */
    private fun look(f: Frame, a: Area): Cell {
        val inset = maxOf(3, a.width / 7)
        val first = f.at(a.left + inset, a.top + inset)
        val kind = kind(first)
        if (kind == Cell.UNKNOWN) return kind
        val corners = intArrayOf(f.at(a.right - 1 - inset, a.top + inset), f.at(a.left + inset, a.bottom - 1 - inset), f.at(a.right - 1 - inset, a.bottom - 1 - inset))
        if (corners.any { gap(it, first) > 14 }) return Cell.UNKNOWN
        // The cells do not touch each other.
        if (kind != Cell.EMPTY) return if (light(f.at((a.right + a.width / 22f).toInt(), (a.top + a.bottom) / 2)) < 60) kind else Cell.UNKNOWN
        // An empty one has an outline.
        val x = (a.left + a.right) / 2
        val y = (a.top + a.bottom) / 2
        fun edge(x: Int, y: Int, dx: Int, dy: Int) = (-1..2).maxOf { light(f.at(x + it * dx, y + it * dy)) } - light(first) > 22
        val sides = listOf(edge(a.left, y, 1, 0), edge(a.right - 1, y, -1, 0), edge(x, a.top, 0, 1), edge(x, a.bottom - 1, 0, -1))
        return if (sides.count { it } >= 3) kind else Cell.UNKNOWN
    }

    /** How many cells of a grid are where they should be; stops when too many are not. */
    private fun cells(f: Frame, layout: SpellLayout, grid: Int): Int {
        var missing = 0
        // From corner to corner: another screen does not go far.
        for (i in 0 until 30) {
            val cell = i * 7 % 30
            if (look(f, layout.cell(grid, cell / 5, cell % 5)) == Cell.UNKNOWN && ++missing > MISSING) return 0
        }
        return 30 - missing
    }

    private fun cells(f: Frame, layout: SpellLayout) = (0..3).sumOf { cells(f, layout, it) }

    /**
     * @param f a frame of [Frame.WORK_WIDTH]
     * @param known where it was the last time
     */
    fun find(f: Frame, known: SpellLayout? = null): SpellLayout? {
        if (known != null && cells(f, known) > 0) return known
        var best = 0
        var first = 0
        var last = 0
        for (top in 120..f.height - 340) {
            val here = cells(f, SpellLayout(top + 0.5f, 1f))
            if (here == 0 || here < best) continue
            if (here > best) first = top
            best = here
            last = top
        }
        return if (best == 0) null else SpellLayout((first + last + 1) / 2f, 1f)
    }

    /** The mark on the left of a guess tells who made it: there is none as long as it is not sent. */
    private fun isSent(f: Frame, layout: SpellLayout, grid: Int, row: Int): Boolean {
        val a = layout.cell(grid, row, 0)
        val c = f.at((a.left - MARK * layout.unit).toInt(), (a.top + a.bottom) / 2)
        return light(c) - minOf(c.red, c.green, c.blue) > 35
    }

    /** How many guesses were made in each grid, which is quicker than reading them. */
    fun guesses(f: Frame, layout: SpellLayout) = (0..3).map { grid -> (0 until SpellLayout.ROWS).count { isSent(f, layout, grid, it) } }

    /** What is in each cell, to notice that it changes. */
    fun look(f: Frame, layout: SpellLayout): List<Int> = (0 until 120).map { look(f, layout.cell(it / 30, it % 30 / 5, it % 5)).ordinal }

    /** The letters typed in a row that is not sent yet. */
    fun typed(f: Frame, layout: SpellLayout, grid: Int, row: Int) =
        (0 until 5).map { best(letter(f, layout.cell(grid, row, it))) }.takeWhile { it != null }.joinToString("")

    /**
     * Reads the grids.
     * @param f every pixel of the screen, from the scores to the last grid at least
     * @param words of the language that is played, to choose between letters that look alike
     */
    fun read(f: Frame, layout: SpellLayout, words: SpellWords? = null): List<SpellGrid> = (0..3).map { read(f, layout, it, words) }

    private fun read(f: Frame, layout: SpellLayout, grid: Int, words: SpellWords?): SpellGrid {
        val rows = ArrayList<SpellRow>()
        for (row in 0 until SpellLayout.ROWS) {
            if (!isSent(f, layout, grid, row)) break
            val cells = (0 until 5).map { layout.cell(grid, row, it) }
            val kinds = cells.map { look(f, it) }
            if (kinds.any { it == Cell.EMPTY || it == Cell.UNKNOWN }) return SpellGrid(rows, false)
            val word = word(cells.map { letter(f, it) }, words) ?: return SpellGrid(rows, false)
            var colors = 0
            for ((i, kind) in kinds.withIndex()) {
                if (kind == Cell.GREEN) colors = colors or (1 shl i)
                if (kind == Cell.YELLOW) colors = colors or (32 shl i)
            }
            rows.add(SpellRow(word, colors))
        }
        return SpellGrid(rows, true)
    }

    /** The grid that the player touched, or -1. */
    fun selected(f: Frame, layout: SpellLayout) = (0..3).firstOrNull { isSelected(f, layout.panel(it), layout.unit) } ?: -1

    /** The selected grid has a white frame. Marks hide a part of the left side. */
    private fun isSelected(f: Frame, panel: Area, unit: Float): Boolean {
        val reach = (2.5f * unit).toInt()
        val spots = (2..8).map { panel.top + panel.height * it / 10 }
        return spots.count { y -> (-reach..reach).any { light(f.at(panel.right + it, y)) > 190 } } >= 5
    }

    /** How much what is written in a cell looks like each letter; null when there is nothing. */
    private fun letter(f: Frame, a: Area): FloatArray? {
        val inset = a.width / 10
        val w = a.width - 2 * inset
        val h = a.height - 2 * inset
        val face = f.at(a.left + a.width / 7, a.top + a.height / 7)
        val gaps = IntArray(w * h) { gap(f.at(a.left + inset + it % w, a.top + inset + it / w), face) }
        val darkest = gaps.sortedArray().let { it[it.size * 97 / 100] }
        if (darkest < 50) return null
        val ink = Ink(w, h, FloatArray(gaps.size) { (gaps[it].toFloat() / darkest).coerceAtMost(1f) })
        val shape = ink.shapes.filter { it.height > 0.3f * minOf(a.width, a.height) }.maxByOrNull { it.width * it.height } ?: return null
        val scores = WordDetector.likeness(ink, shape, OpenSansLetters.CAPITALS).copyOf(SpellWords.ALPHABET.length)
        // The same letter with something above.
        val n = 'N' - 'A'
        val isTilde = ink.shapes.any { it !== shape && it.y1 <= shape.y0 + 1 && it.width > 0.3f * shape.width && it.x0 < shape.x1 && it.x1 > shape.x0 }
        scores[scores.size - 1] = if (isTilde) scores[n] else -1f
        if (isTilde) scores[n] = -1f
        return scores
    }

    private fun best(scores: FloatArray?): Char? {
        val i = scores?.indices?.maxByOrNull { scores[it] } ?: return null
        return if (scores[i] < LIKE) null else SpellWords.ALPHABET[i]
    }

    /** The word that five pictures look like; null when that is not clear. */
    private fun word(letters: List<FloatArray?>, words: SpellWords?): String? {
        if (letters.any { it == null }) return null
        val seen = letters.map { best(it) }
        val plain = if (null in seen) null else seen.joinToString("")
        if (words == null || plain != null && words.find(plain) >= 0) return plain
        // The closest word, when there is no doubt about it.
        var first = -9f
        var second = -9f
        var found = -1
        for (word in 0 until words.size) {
            var sum = 0f
            for (i in 0 until 5) sum += letters[i]!![words.letters[word] ushr 5 * i and 31].let { if (it < 0.55f) -9f else it }
            if (sum > first) {
                second = first
                first = sum
                found = word
            } else if (sum > second) second = sum
        }
        val sum = letters.sumOf { it!!.max().toDouble() }
        if (found >= 0 && first > sum - 0.15f && first - second > 0.1f) return words.text(found)
        // Our lists do not have all the words of the game.
        return plain.takeIf { letters.all { scores -> scores!!.sortedArray().let { it[it.size - 1] - it[it.size - 2] > 0.1f } } }
    }

    /** The points of both players, mine first, when they can be read above the grids. */
    fun scores(f: Frame, layout: SpellLayout): Pair<Int, Int>? {
        val u = layout.unit
        fun number(left: Int, right: Int): Int? {
            val area = Area((left * u).toInt(), (layout.top - 143 * u).toInt(), (right * u).toInt(), (layout.top - 106 * u).toInt())
            return NumberReader.read(f, area, 23f * u, OpenSans.BOLD.take(10)) { c -> ((light(c) - minOf(c.red, c.green, c.blue)) / 100f).coerceIn(0f, 1f) }.singleOrNull()?.value
        }
        val theirs = number(1, 62) ?: return null
        return (number(298, 359) ?: return null) to theirs
    }

    private val ROWS_OF_KEYS = listOf(
        listOf("AZERTYUIOP", "QSDFGHJKLM", "WXCVBN"), listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"), listOf("QWERTYUIOP", "ASDFGHJKLÑ", "ZXCVBNM")
    )

    /**
     * Finds the keys, whatever their colors are.
     * @param f every pixel of the screen, from under the grids to the bottom
     * @param unit see [SpellLayout]
     */
    fun keyboard(f: Frame, unit: Float): SpellKeyboard? {
        val ground = f.at((3 * unit).toInt(), (2 * unit).toInt())
        // The chat under the keyboard is darker.
        val mask = BooleanArray(f.width * f.height) { light(f.pixels[it]) - light(ground) > 12 }
        val blobs = Grid.blobs(mask, f.width, f.height, (300 * unit * unit).toInt()).filter { it.height > 30 * unit && it.height < 50 * unit && it.width < 65 * unit }
        val rows = ArrayList<ArrayList<Area>>()
        for (b in blobs.sortedBy { it.minY }) {
            val area = Area(b.minX, b.minY, b.maxX + 1, b.maxY + 1)
            val row = rows.lastOrNull()?.takeIf { area.top - it[0].top < 15 * unit } ?: ArrayList<Area>().also { rows.add(it) }
            row.add(area)
        }
        if (rows.size != 3) return null
        rows.forEach { row -> row.sortBy { it.left } }
        // Those on both sides of the last row are wider.
        val wide = rows[2].filter { it.width > 37 * unit }
        rows[2].removeAll(wide.toSet())
        val seen = rows.map { row -> row.map { best(letter(f, it)) } }
        val (names, same) = ROWS_OF_KEYS.filter { it.indices.all { i -> it[i].length == rows[i].size } }
            .map { it to it.indices.sumOf { i -> it[i].indices.count { k -> it[i][k] == seen[i][k] } } }.maxByOrNull { it.second } ?: return null
        if (same < names.sumOf { it.length } * 3 / 4) return null
        val keys = HashMap<Char, Area>()
        for ((i, row) in rows.withIndex()) for ((k, area) in row.withIndex()) keys[names[i][k]] = area
        return SpellKeyboard(keys, wide.firstOrNull())
    }

    private const val MISSING = 3
    /** From the left of a row to the middle of its mark. */
    private const val MARK = 4.5f
    private const val LIKE = 0.75f
}
