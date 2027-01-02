package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where the tiles are, in pixels of the frame. ([left], [top]) is the middle of the first one. */
class WordGrid(val columns: Int, val left: Float, val top: Float, val pitch: Float) {
    val radius get() = pitch * 0.373f
    val size get() = columns * columns

    fun center(tile: Int) = Pt(left + tile % columns * pitch, top + tile / columns * pitch)

    fun scaled(scale: Float) = WordGrid(columns, left * scale, top * scale, pitch * scale)

    /** The same in an image that starts at this point. */
    fun from(x: Int, y: Int) = WordGrid(columns, left - x, top - y, pitch)
}

/** Reads the screen of Wordbox, "boîte à mots": round tiles in a square, joined by lines. */
object WordDetector {
    private const val DIGIT_WIDTH = 10
    /** How much higher than its middle the face of a tile is: there is an edge below. */
    private const val FACE = 0.055f
    /** Pitch of the tiles for a frame of [Frame.WORK_WIDTH], by number of columns. */
    private val PITCHES = mapOf(4 to 85.5f, 5 to 68.35f)
    private const val SHIFT = 60
    /** From the middle of the grid to that of the text that tells the shortest length. */
    private const val LABEL = 183.5f
    private val SHIFTS = intArrayOf(0, -10, 10, -20, 20)

    /** Places above the letter, which nothing covers: they tell the color of the tile. */
    private val above = listOf(60, 75, 105, 120).map { Pt(0.84f * cos(Math.toRadians(it.toDouble())).toFloat(), -0.84f * sin(Math.toRadians(it.toDouble())).toFloat()) }

    private fun Frame.near(x: Float, y: Float) = at(x.toInt(), y.toInt())

    private fun gap(a: Int, b: Int) = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

    /** The color of a tile, or null when it is not the same everywhere. */
    private fun face(f: Frame, grid: WordGrid, tile: Int): Int? {
        val c = grid.center(tile)
        val colors = above.map { f.near(c.x + it.x * grid.radius, c.y + it.y * grid.radius) }
        return colors[1].takeIf { first -> colors.all { gap(it, first) < 24 } }
    }

    /** @param known where it was the last time */
    fun find(f: Frame, known: WordGrid? = null): WordGrid? {
        if (known != null && isGrid(f, known)) return known
        for ((columns, pitch) in PITCHES) {
            val size = pitch * f.width / Frame.WORK_WIDTH
            val left = (f.width - (columns - 1) * size) / 2
            // From the middle of the screen outwards.
            for (i in 0..2 * SHIFT) {
                val shift = if (i % 2 == 0) i / 2 else -(i + 1) / 2
                val grid = WordGrid(columns, left, (f.height - (columns - 1) * size) / 2 + shift, size)
                if (isGrid(f, grid)) return centered(f, grid)
            }
        }
        return null
    }

    /** The same grid where its tiles really are: the letters can be seen from a bit higher or lower too. */
    private fun centered(f: Frame, grid: WordGrid): WordGrid {
        fun at(shift: Int) = WordGrid(grid.columns, grid.left, grid.top + shift, grid.pitch)
        val reach = (grid.pitch / 2).toInt()
        var best = 0
        // One line away, it is as good.
        var most = fit(f, grid) + grid.size / 2
        for (i in 2..2 * reach + 1) {
            val shift = if (i % 2 == 0) i / 2 else -(i / 2)
            val fit = fit(f, at(shift))
            if (fit > most) {
                most = fit
                best = shift
            }
        }
        return if (best != 0 && isGrid(f, at(best))) at(best) else grid
    }

    /** How many places around the tiles are what they must be: the tile inside its edge, and something else outside. */
    private fun fit(f: Frame, grid: WordGrid): Int {
        var good = 0
        for (tile in 0 until grid.size) {
            val c = grid.center(tile).let { Pt(it.x, it.y - FACE * grid.radius) }
            val face = f.near(c.x + above[1].x * grid.radius, c.y + above[1].y * grid.radius)
            for (at in aside) {
                if (gap(f.near(c.x + 0.86f * at.x * grid.radius, c.y + 0.86f * at.y * grid.radius), face) < 24) good++
                if (gap(f.near(c.x + 1.24f * at.x * grid.radius, c.y + 1.24f * at.y * grid.radius), face) > 40) good++
            }
        }
        return good
    }

    /** Between the lines that go to the other tiles. */
    private val aside = (0 until 8).map { (it + 0.5) * 2 * PI / 8 }.map { Pt(cos(it).toFloat(), sin(it).toFloat()) }

    private fun isGrid(f: Frame, grid: WordGrid): Boolean {
        val faces = ArrayList<Int>()
        for (tile in 0 until grid.size) faces.add(face(f, grid, tile) ?: return false)
        val common = faces.maxByOrNull { a -> faces.count { gap(a, it) < 16 } }!!
        if (faces.count { gap(common, it) < 16 } * 2 < grid.size) return false
        for (tile in 0 until grid.size) {
            val c = grid.center(tile)
            // Between the tiles, away from the lines that join them, then the letter.
            if (tile % grid.columns < grid.columns - 1 && gap(f.near(c.x + grid.pitch / 2, c.y + grid.pitch / 4), common) < 40) return false
            if (shades(f, grid, tile, faces[tile]).none { it > 0.35f }) return false
        }
        return true
    }

    private const val SPOTS = 5

    /** How dark the middle of a tile is in a few places, to notice another letter. */
    private fun shades(f: Frame, grid: WordGrid, tile: Int, face: Int): FloatArray {
        val c = grid.center(tile)
        val step = grid.radius * 0.18f
        return FloatArray(SPOTS * SPOTS) {
            val x = c.x + (it % SPOTS - 2) * step
            val y = c.y + (it / SPOTS - 2) * step
            var sum = 0
            for (dy in 0..1) for (dx in 0..1) sum += gap(f.near(x + 2 * dx - 1, y + 2 * dy - 1), face)
            sum / 4 / 255f
        }
    }

    /** What the tiles look like while nobody touches them. */
    class Look(internal val faces: List<Int>, internal val shades: List<FloatArray>)

    fun look(f: Frame, grid: WordGrid): Look? {
        val faces = (0 until grid.size).map { face(f, grid, it) ?: return null }
        return Look(faces, faces.indices.map { shades(f, grid, it, faces[it]) })
    }

    /** The tiles that the finger went through: they change color. */
    fun lit(f: Frame, grid: WordGrid, look: Look) = (0 until grid.size).filter {
        val c = grid.center(it)
        above.count { p -> gap(f.near(c.x + p.x * grid.radius, c.y + p.y * grid.radius), look.faces[it]) > 40 } >= 3
    }

    /** How many tiles, among those that are not [lit], do not have the letter of [look]. */
    fun changed(f: Frame, grid: WordGrid, look: Look, lit: List<Int>) = (0 until grid.size).count { tile ->
        tile !in lit && shades(f, grid, tile, look.faces[tile]).let { now -> now.indices.sumOf { abs(now[it] - look.shades[tile][it]).toDouble() } / now.size > 0.2 }
    }

    /** Whether the letters are the ones of [look], with nothing over them. */
    fun isSame(f: Frame, grid: WordGrid, look: Look): Boolean {
        val lit = lit(f, grid, look)
        return lit.size <= grid.size / 2 && changed(f, grid, look, lit) <= 2
    }

    /**
     * Reads the letters.
     * @param f every pixel of the screen, where [grid] is
     * @return null when one of them is not clear
     */
    fun read(f: Frame, grid: WordGrid): WordBoard? {
        val faces = (0 until grid.size).map { face(f, grid, it) ?: return null }
        val common = faces.maxByOrNull { a -> faces.count { gap(a, it) < 16 } }!!
        // While a finger is on the grid, there is no telling which one is special.
        val special = faces.indices.filter { gap(faces[it], common) > 40 }
        if (special.size > 1) return null
        val tiles = Parallel.map(grid.size) { letters(f, grid, it, faces[it]) }.map { it ?: return null }
        val (language, least) = label(f, grid)
        return WordBoard(grid.columns, tiles, special.firstOrNull() ?: -1, least ?: 3, language)
    }

    private fun letters(f: Frame, grid: WordGrid, tile: Int, face: Int): String? {
        val c = grid.center(tile)
        // All of the face: "J" and "Q" go lower than the others.
        val half = (0.9f * grid.radius).toInt()
        val x0 = c.x.roundToInt() - half
        val y0 = (c.y - FACE * grid.radius).roundToInt() - half
        val size = 2 * half
        val round = half * half
        val gaps = IntArray(size * size) {
            val dx = it % size - half
            val dy = it / size - half
            if (dx * dx + dy * dy > round) 0 else gap(f.at(x0 + it % size, y0 + it / size), face)
        }
        val darkest = gaps.sortedArray().let { it[it.size * 97 / 100] }
        if (darkest < 60) return null
        val ink = Ink(size, size, FloatArray(gaps.size) { (gaps[it].toFloat() / darkest).coerceAtMost(1f) })
        val tall = ink.shapes.filter { it.height > 0.4f * grid.radius }.sortedBy { it.x0 }
        if (tall.isEmpty() || tall.size > 3) return null
        val text = StringBuilder()
        for ((i, s) in tall.withIndex()) {
            val dotted = i > 0 && ink.shapes.any { it !== s && it.y1 <= s.y0 + 1 && it.x0 < s.x1 && it.x1 > s.x0 }
            text.append(letter(ink, s, if (i == 0) OpenSansLetters.CAPITALS else OpenSansLetters.SMALL, 0.8f, dotted) ?: return null)
        }
        return text.toString()
    }

    /** How much a shape looks like each letter: 1 for the same picture. */
    internal fun likeness(ink: Ink, s: Ink.Shape, font: List<FloatArray>): FloatArray {
        val scores = FloatArray(26) { -1f }
        for (above in 0..1) for (below in 0..1) {
            val seen = ink.cells((s.x0 + s.x1) / 2f, s.y0 - above * 0.5f, s.y1 + below * 0.5f, OpenSansLetters.COLUMNS, s)
            for (i in scores.indices) scores[i] = maxOf(scores[i], Ink.likeness(seen, font[i]))
        }
        return scores
    }

    private fun letter(ink: Ink, s: Ink.Shape, font: List<FloatArray>, least: Float, dotted: Boolean = false): Char? {
        val scores = likeness(ink, s, font)
        // The same bar: only the dot tells them apart.
        if (font === OpenSansLetters.SMALL) scores[if (dotted) 'l' - 'a' else 'i' - 'a'] = -1f
        val best = scores.indices.maxByOrNull { scores[it] }!!
        return if (scores[best] < least) null else 'A' + best
    }

    /** "MINIMUM LETTERS: 3": the language of the game, and the shortest words that count. */
    private fun label(f: Frame, grid: WordGrid): Pair<WordLanguage?, Int?> {
        // It can be a bit closer or further on another phone.
        for (shift in SHIFTS) label(f, grid, shift).let { if (it.first != null) return it }
        return null to null
    }

    private fun label(f: Frame, grid: WordGrid, shift: Int): Pair<WordLanguage?, Int?> {
        val unit = f.width / Frame.WORK_WIDTH.toFloat()
        val middle = grid.top + (grid.columns - 1) * grid.pitch / 2 + (LABEL + shift) * unit
        val area = Area((22 * unit).toInt(), (middle - 8 * unit).toInt(), (136 * unit).toInt(), minOf(f.height, (middle + 8 * unit).toInt()))
        if (area.height < 4) return null to null
        // The darkest part of a color tells white letters from any other one. In a video, how light they are is less blurred.
        val sharp = label(f, area, unit) { minOf(it.red, it.green, it.blue).toFloat() }
        if (sharp.first != null && sharp.second != null) return sharp
        val blurred = label(f, area, unit) { 0.3f * it.red + 0.59f * it.green + 0.11f * it.blue }
        return (sharp.first ?: blurred.first) to (sharp.second ?: blurred.second)
    }

    private fun label(f: Frame, area: Area, unit: Float, light: (Int) -> Float): Pair<WordLanguage?, Int?> {
        val whites = FloatArray(area.width * area.height) { light(f.at(area.left + it % area.width, area.top + it / area.width)) }
        val sorted = whites.sortedArray()
        val ground = sorted[whites.size / 2]
        if (ground > 215) return null to null
        // The middle of these thin letters is not really white once it is blurred.
        val white = minOf(255f, sorted[whites.size * 98 / 100]).coerceAtLeast(ground + 30)
        val ink = Ink(area.width, area.height, FloatArray(whites.size) { ((whites[it] - ground) / (white - ground)).coerceIn(0f, 1f) })
        val shapes = ink.shapes.filter { it.height in (4.5f * unit).toInt()..(8 * unit).toInt() }.sortedBy { it.x0 }
        if (shapes.size < 6) return null to null
        val text = shapes.dropLast(1).joinToString("") { (letter(ink, it, OpenSansLetters.CAPITALS, 0.6f) ?: '?').toString() }
        val alike = WordLanguage.entries.map { it to alike(text, it.label) }.sortedByDescending { it.second }
        val language = alike[0].takeIf { it.second > 0.72f || it.second > 0.5f && it.second - alike[1].second > 0.15f }?.first
        return language to least(ink, shapes.last())
    }

    /** The shortest length that counts. */
    private fun least(ink: Ink, s: Ink.Shape): Int? {
        val scores = (0..9).associateWith { digit ->
            (-1..1).maxOf { Ink.likeness(ink.cells((s.x0 + s.x1 + it) / 2f, s.y0.toFloat(), s.y1.toFloat(), DIGIT_WIDTH, s), OpenSans.BOLD[digit]) }
        }.entries.sortedByDescending { it.value }
        return scores[0].takeIf { it.key in 3..8 && it.value > 0.65f && it.value - scores[1].value > 0.06f }?.key
    }

    /** 1 for the same text, 0 when nothing is common: letters in the same order. */
    private fun alike(a: String, b: String): Float {
        val common = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in a.indices) for (j in b.indices) {
            common[i + 1][j + 1] = if (a[i] == b[j]) common[i][j] + 1 else maxOf(common[i][j + 1], common[i + 1][j])
        }
        return 2f * common[a.length][b.length] / (a.length + b.length)
    }
}
