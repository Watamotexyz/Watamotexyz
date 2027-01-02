package com.watamote.plato.core

import kotlin.math.sqrt

/** The bubbles of Bubble Bay. A color is a number from 1; [NONE] is an empty cell. */
object Bay {
    const val NONE = 0
    val NAMES = listOf("", "rouge", "orange", "jaune", "verte", "turquoise", "bleue", "violette", "rose")
    /** Distance between two rows, when the one between two bubbles of a row is 1. */
    val ROW = sqrt(0.75f)
    const val USUAL_COLUMNS = 9
}

/**
 * Where the bubbles can be. Every second row is shifted by half a bubble and has one less. Lengths
 * are in widths of a bubble, from the left wall and from the middle of the first row.
 * @param columns how many bubbles there are in a wide row
 * @param rows how many rows there are above the line that no bubble may cross
 * @param firstIsWide whether the first row, the one that holds the others, is a wide one
 */
data class BayShape(val columns: Int, val rows: Int, val firstIsWide: Boolean) {
    val cells get() = columns * rows

    fun isWide(row: Int) = (row and 1 == 0) == firstIsWide
    fun count(row: Int) = if (isWide(row)) columns else columns - 1
    fun cell(row: Int, column: Int) = row * columns + column
    fun row(cell: Int) = cell / columns
    fun column(cell: Int) = cell % columns
    fun isCell(row: Int, column: Int) = row in 0 until rows && column in 0 until count(row)
    fun x(cell: Int) = column(cell) + if (isWide(row(cell))) 0.5f else 1f
    fun y(cell: Int) = row(cell) * Bay.ROW

    /** The cells that touch each one. */
    val around: Array<IntArray> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Array(cells) { cell ->
            val r = row(cell)
            val c = column(cell)
            if (!isCell(r, c)) return@Array IntArray(0)
            // In the rows above and below, a wide row starts half a bubble more to the left.
            val left = if (isWide(r)) c - 1 else c
            listOf(r to c - 1, r to c + 1, r - 1 to left, r - 1 to left + 1, r + 1 to left, r + 1 to left + 1)
                .filter { (a, b) -> isCell(a, b) }.map { (a, b) -> cell(a, b) }.toIntArray()
        }
    }
}

/** Where the game is in a picture. Lengths are in pixels. */
data class BayPlace(
    val left: Float, val right: Float, val top: Float,
    /** The dashed line. */
    val limit: Float,
    /** The bubble to shoot, and the one that comes after it. */
    val shooter: Pt, val next: Pt
) {
    val width get() = right - left
    val middle get() = (left + right) / 2
    /** One pixel of a screen that is 720 wide, for what the game draws at a fixed size. */
    val unit get() = width / 626f
}

/** All that can be seen. */
data class BaySight(
    val place: BayPlace, val shape: BayShape, val cells: List<Int>,
    /** Middle of the first row, in pixels. */
    val firstRow: Float,
    val color: Int, val next: Int,
    /** Whether a bubble flies or falls. */
    val isMoving: Boolean = false
) {
    /** From the middle of a bubble to the next one, in pixels. */
    val pitch get() = place.width / shape.columns
    val count get() = cells.count { it != Bay.NONE }
    /** The bubble to shoot, in the lengths of [shape]. */
    val from get() = at(place.shooter)

    fun at(p: Pt) = Pt((p.x - place.left) / pitch, (p.y - firstRow) / pitch)
    fun onScreen(x: Float, y: Float) = Pt(place.left + x * pitch, firstRow + y * pitch)
    fun onScreen(p: Pt) = onScreen(p.x, p.y)
    fun middle(cell: Int) = onScreen(shape.x(cell), shape.y(cell))
}
