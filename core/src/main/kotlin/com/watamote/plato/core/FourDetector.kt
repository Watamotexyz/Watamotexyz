package com.watamote.plato.core

/** Where a "4 in a row" grid is on screen. */
class FourGrid(val left: Float, val top: Float, val width: Float, val height: Float) {
    val bottom get() = top + height
    val cellRadius get() = width * 0.061f

    /** Rows count from the bottom, like in [FourSolver]. */
    fun center(column: Int, row: Int) = Pt(
        left + width * (0.0725f + 0.1425f * column),
        top + height * (0.0853f + 0.1659f * (FourSolver.ROWS - 1 - row))
    )
}

/** Pieces as [FourSolver] bitboards. */
data class FourBoard(val mine: Long, val theirs: Long)

object FourDetector {
    /** A flat panel with seven columns of six round openings, centered on the screen. */
    fun findGrid(f: Frame): FourGrid? =
        // The ring around the last piece can break one of these lines, never the three of them.
        listOf(1, 3, 5).firstNotNullOfOrNull { findGrid(f, (f.width * (0.0211f + 0.1370f * it)).toInt()) }

    /** @param x a column of the screen that runs between two columns of the grid. */
    private fun findGrid(f: Frame, x: Int): FourGrid? {
        var start = 0
        for (y in 1..f.height) {
            if (y < f.height && f.at(x, y).near(f.at(x, start), 24)) continue
            if (y - start in f.width * 6 / 10..f.width * 11 / 10) {
                val height = (y - start).toFloat()
                val width = height * 690f / 592f
                val grid = FourGrid((f.width - width) / 2f, start.toFloat(), width, height)
                if (grid.left >= 0f && looksLikeGrid(f, grid, f.at(x, start + 2))) return grid
            }
            start = y
        }
        return null
    }

    private fun looksLikeGrid(f: Frame, g: FourGrid, panel: Int): Boolean {
        fun isPanel(a: Pt, b: Pt) = f.at(((a.x + b.x) / 2).toInt(), ((a.y + b.y) / 2).toInt()).near(panel, 24)
        for (c in 0 until FourSolver.COLUMNS) for (r in 0 until FourSolver.ROWS) {
            val p = g.center(c, r)
            if (f.at(p.x.toInt(), p.y.toInt()).near(panel, 30)) return false
            if (c > 0 && r > 0 && !isPanel(p, g.center(c - 1, r - 1))) return false
        }
        return true
    }

    /**
     * Reads the pieces, or null while something moves over the grid.
     * @param turn tells which side of the header is mine; each player's piece is shown there.
     */
    fun read(f: Frame, g: FourGrid, turn: Turn): FourBoard? {
        val side = if (turn.x > f.width / 2f) 1 else -1
        val tokenY = turn.y - 26.5f
        val tokenX = turn.x + side * 40.5f
        val myColor = f.mean(tokenX, tokenY, 5)
        val theirColor = f.mean(f.width - tokenX, tokenY, 5)
        if (myColor.near(theirColor, 60)) return null

        var mine = 0L
        var theirs = 0L
        val openings = ArrayList<Int>()
        for (c in 0 until FourSolver.COLUMNS) for (r in 0 until FourSolver.ROWS) {
            val p = g.center(c, r)
            val color = f.mean(p.x, p.y, (g.cellRadius * 0.55f).toInt())
            when {
                color.near(myColor, 70) -> mine = mine or FourSolver.bit(c, r)
                color.near(theirColor, 70) -> theirs = theirs or FourSolver.bit(c, r)
                else -> openings.add(color)
            }
        }
        if (openings.any { !it.near(openings[openings.size / 2], 45) }) return null
        val board = FourBoard(mine, theirs)
        return board.takeIf { isPossible(it) }
    }

    /** No floating piece, and it is really my turn. */
    private fun isPossible(b: FourBoard): Boolean {
        val all = b.mine or b.theirs
        val lead = java.lang.Long.bitCount(b.theirs) - java.lang.Long.bitCount(b.mine)
        return FourSolver.possible(all) and all == 0L && lead in 0..1
    }

    private fun Frame.at(x: Int, y: Int) = pixels[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]

    private fun Int.near(other: Int, tolerance: Int) = near(other.red, other.green, other.blue, tolerance)

    private fun Frame.mean(cx: Float, cy: Float, radius: Int): Int {
        var r = 0
        var g = 0
        var b = 0
        var n = 0
        for (dy in -radius..radius) for (dx in -radius..radius) {
            if (dx * dx + dy * dy > radius * radius) continue
            val c = at(cx.toInt() + dx, cy.toInt() + dy)
            r += c.red
            g += c.green
            b += c.blue
            n++
        }
        return argb(r / n, g / n, b / n)
    }
}
