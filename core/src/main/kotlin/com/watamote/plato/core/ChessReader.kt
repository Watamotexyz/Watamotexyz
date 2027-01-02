package com.watamote.plato.core

/**
 * Reads the same chess board again and again: only the squares that changed since the last time are worked
 * on. Used from one thread at a time.
 */
class ChessReader {
    private var grid: ChessGrid? = null
    private var width = 0
    private var height = 0
    private var side = 0
    private var looks: ChessLooks? = null
    private val cells = arrayOfNulls<ChessDetector.Cell>(64)
    private val kinds = arrayOfNulls<ChessDetector.Kind>(64)
    /** Some pixels of each square, to see whether it changed, and where they are. */
    private var spots = IntArray(0)
    private val seen = IntArray(64 * SPOTS * SPOTS)
    private var covers = emptyList<BoardCover>()
    private val hidden = arrayOfNulls<ByteArray>(64)
    private var last: ChessSight? = null

    /**
     * @param f every pixel of the screen, or of the part of it around the board
     * @param g the board, in pixels of [f]
     * @param side my color, or 0 to guess it from the pieces
     * @param covers what our own drawing hides
     * @return the same object as the last time when nothing changed, or null when these are no chess pieces
     */
    fun read(f: Frame, g: ChessGrid, side: Int, looks: ChessLooks = ChessLooks.USUAL, covers: List<BoardCover> = emptyList()): ChessSight? {
        val isNew = BooleanArray(64)
        if (g !== grid || f.width != width || f.height != height) {
            grid = g
            width = f.width
            height = f.height
            spots = places(f, g)
            cells.fill(null)
        }
        if (looks !== this.looks) {
            this.looks = looks
            cells.fill(null)
        }
        if (covers != this.covers) {
            this.covers = covers
            for (i in 0 until 64) {
                val now = hide(i)
                if (!now.contentEquals(hidden[i])) cells[i] = null
                hidden[i] = now
            }
        }
        for (i in 0 until 64) isNew[i] = hasChanged(f, i) || cells[i] == null
        val changed = (0 until 64).filter { isNew[it] }
        if (changed.isEmpty() && side == this.side) return last
        this.side = side
        fun work(i: Int) {
            val cell = ChessDetector.look(f, g, i, looks, hidden[i])
            cells[i] = cell
            kinds[i] = if (cell.isTaken) ChessDetector.recognize(cell, looks.outlines) else null
        }
        // Waking up the other cores is not worth it for a few squares.
        if (changed.size < 6) changed.forEach(::work) else Parallel.map(changed.size) { work(changed[it]) }
        return ChessDetector.sight(cells.map { it!! }, kinds.asList(), side, looks).also { last = it }
    }

    private fun places(f: Frame, g: ChessGrid) = IntArray(seen.size) { n ->
        val i = n / (SPOTS * SPOTS)
        val x = g.left + (i % 8 + (n % SPOTS + 0.5f) / SPOTS) * g.pitch
        val y = g.top + (i / 8 + (n / SPOTS % SPOTS + 0.5f) / SPOTS) * g.pitch
        y.toInt().coerceIn(0, f.height - 1) * f.width + x.toInt().coerceIn(0, f.width - 1)
    }

    private fun hasChanged(f: Frame, i: Int): Boolean {
        var isOther = false
        for (n in i * SPOTS * SPOTS until (i + 1) * SPOTS * SPOTS) {
            val c = f.pixels[spots[n]]
            if (c == seen[n]) continue
            seen[n] = c
            isOther = true
        }
        return isOther
    }

    private fun hide(i: Int): ByteArray? {
        val over = covers.filter { i in it.squares }
        if (over.isEmpty()) return null
        val n = ChessDetector.CELLS
        // Each part is as large as what can be in its middle: a bit of the drawing is enough to spoil it.
        val half = 0.9f / n / 2
        return ByteArray(n * n) { k ->
            val x = 0.05f + 0.9f * (k % n + 0.5f) / n
            val y = 0.05f + 0.9f * (k / n + 0.5f) / n
            var by = BoardCover.By.NOTHING
            for (cover in over) for (dy in -1..1) for (dx in -1..1) {
                val here = cover.at(i, x + dx * half, y + dy * half)
                if (here.ordinal > by.ordinal) by = here
            }
            by.ordinal.toByte()
        }
    }

    private companion object {
        /** In each direction: nothing that matters is between them. */
        const val SPOTS = 14
    }
}
