package com.watamote.plato.core

/**
 * Works out "4 in a row" positions to the end of the game: win, draw or loss when nobody makes a
 * mistake. Several threads can share one of these, each with its own [Search].
 *
 * Bits are laid out like in [FourSolver].
 */
internal class FourProof(tableBits: Int = 20) {
    private val shift = 64 - tableBits
    /** The position, then the best and the worst result known for it, and the column to look at first. */
    private val table = LongArray(1 shl tableBits)

    /** Thrown when the time is over. */
    class OutOfTime : RuntimeException(null, null, false, false)

    /** @param deadline as in [System.nanoTime] */
    inner class Search(private val deadline: Long) {
        private val moves = LongArray((CELLS + 1) * FourSolver.COLUMNS)
        private val values = IntArray((CELLS + 1) * FourSolver.COLUMNS)
        var nodes = 0L
            private set

        /** 1 win, 0 draw, -1 loss for the player to move, whose pieces are [me]. Nobody has a four yet. */
        fun outcome(me: Long, all: Long): Int {
            val stones = java.lang.Long.bitCount(all)
            return if (reaches(me, all, stones, 1)) 1 else if (reaches(me, all, stones, 0)) 0 else -1
        }

        /** Can the player to move get at least [goal]: 1 to win, 0 to draw? */
        private fun reaches(me: Long, all: Long, stones: Int, goal: Int): Boolean {
            if (++nodes and 1023L == 0L && System.nanoTime() > deadline) throw OutOfTime()
            val possible = FourSolver.possible(all)
            if (possible == 0L) return goal == 0
            val other = me xor all
            if (FourSolver.winningCells(me, all) and possible != 0L) return true
            val threats = FourSolver.winningCells(other, all)
            var next = possible
            val forced = possible and threats
            if (forced != 0L) {
                if (forced and (forced - 1) != 0L) return false
                next = forced
            }
            // Playing right under a winning cell of the opponent hands it over.
            next = next and (threats ushr 1).inv()
            if (next == 0L) return false
            if (stones >= CELLS - 2) return goal == 0

            val empty = BOARD xor all
            if (goal > 0) {
                if (!FourSolver.hasFour(me or empty)) return false
                // With an even number of cells left in every column the other player can always
                // answer in the same one, and so gets every other row.
                if (evenColumns(all) && !FourSolver.hasFour(me or (empty and FourSolver.ODD_ROWS))) return false
            } else {
                if (!FourSolver.hasFour(other or empty)) return true
                if (evenColumns(all) && FourSolver.hasFour(other or (empty and FourSolver.ODD_ROWS.inv())) &&
                    !FourSolver.hasFour(me or (empty and FourSolver.ODD_ROWS))
                ) return false
            }
            if (stones == FourBook.PIECES) return FourBook.outcome(me, all) >= goal

            val key = key(me, all, stones)
            val slot = (key * HASH ushr shift).toInt()
            val entry = table[slot]
            val known = entry ushr DATA_BITS == key
            var low = -1
            var high = 1
            var first = 0L
            if (known) {
                low = (entry and 3).toInt() - 1
                high = (entry ushr 2 and 3).toInt() - 1
                if (low >= goal) return true
                if (high < goal) return false
                first = next and FourSolver.columnMask((entry ushr 4 and 7).toInt())
            }

            // Moves that create the most winning cells first, then the center ones.
            val base = stones * FourSolver.COLUMNS
            var count = 0
            for (c in FourSolver.CENTER_FIRST) {
                val move = next and FourSolver.columnMask(c)
                if (move == 0L) continue
                val value = if (move == first) 100 else worth(FourSolver.winningCells(me or move, all or move), stones)
                var i = count++
                while (i > 0 && values[base + i - 1] < value) {
                    values[base + i] = values[base + i - 1]
                    moves[base + i] = moves[base + i - 1]
                    i--
                }
                values[base + i] = value
                moves[base + i] = move
            }
            var best = moves[base]
            var found = false
            for (i in 0 until count) {
                val move = moves[base + i]
                if (!reaches(other, all or move, stones + 1, 1 - goal)) {
                    best = move
                    found = true
                    break
                }
            }
            if (found) low = goal else high = goal - 1
            val column = java.lang.Long.numberOfTrailingZeros(best) / 7
            table[slot] = key shl DATA_BITS or (column.toLong() shl 4) or (high + 1L shl 2) or (low + 1L)
            return found
        }
    }

    companion object {
        private const val CELLS = FourSolver.CELLS
        private const val DATA_BITS = 7
        private const val BOTTOM = 0x0000040810204081L // row 0 of the seven columns
        private const val BOARD = BOTTOM * 0x3f
        private const val HASH = -7046029254386353131L
        /** Up to there, a position and its image in a mirror are worth looking up as one. */
        private const val MIRRORED = 14
        /** Is the number of pieces in every column even? */
        private fun evenColumns(all: Long): Boolean {
            // The lowest empty cell of each column, or the extra bit over a full one.
            val tops = all + BOTTOM
            return tops and (BOTTOM * 0b0101010) == 0L
        }

        /** Winning cells on the rows that the player will be able to fill count more. */
        private fun worth(cells: Long, stones: Int): Int {
            val rows = if (stones % 2 == 0) FourSolver.ODD_ROWS else FourSolver.ODD_ROWS shl 1
            return 2 * java.lang.Long.bitCount(cells) + java.lang.Long.bitCount(cells and rows)
        }

        private fun key(me: Long, all: Long, stones: Int): Long {
            val key = me + all
            return if (stones > MIRRORED) key else minOf(key, FourBook.mirror(key))
        }
    }
}
