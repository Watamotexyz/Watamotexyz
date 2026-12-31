package com.watamote.plato.core

/**
 * Exact outcome of every quiet position with [PIECES] pieces on the grid, built by
 * tools/four_book.py. Asking about any other position returns noise.
 */
internal object FourBook {
    const val PIECES = 11

    private val data: ByteArray =
        FourBook::class.java.getResourceAsStream("/four_book.bin")!!.use { it.readBytes() }
    private val block: Long =
        (0..3).fold(0L) { acc, i -> acc shl 8 or (data[i].toLong() and 0xff) }

    /** 1 win, 0 draw, -1 loss for the player to move, whose pieces are [mine]. */
    fun outcome(mine: Long, all: Long): Int {
        val key = mine + all
        var x = minOf(key, mirror(key)) * -7046029254386353131L // 0x9E3779B97F4A7C15
        x = x xor (x ushr 32)
        x *= -2960836687051489901L // 0xD6E8FEB86659FD93
        x = x xor (x ushr 32)
        return when (cell(x, 0) xor cell(x, 1) xor cell(x, 2)) {
            1 -> 1
            2 -> -1
            else -> 0
        }
    }

    private fun cell(hash: Long, i: Int): Int {
        val index = i * block + ((hash ushr 21 * i and 0x1fffff) * block ushr 21)
        return data[4 + (index ushr 2).toInt()].toInt() ushr (index.toInt() and 3) * 2 and 3
    }

    /** Swaps the seven 7-bit columns left to right. */
    private fun mirror(bits: Long): Long {
        var out = 0L
        for (c in 0 until 7) out = out or ((bits ushr 7 * c and 0x7f) shl 7 * (6 - c))
        return out
    }
}
