package com.watamote.plato.core

/**
 * Tells whose turn it is from the lines alone. The header is not enough: it still says that it is my
 * turn for a moment after I played, and sometimes again before the line of the other player shows.
 */
object BoxTurns {
    /**
     * Can it be my turn with the lines [now], when it was my turn with those [before]? Only a line that closes
     * no box ends a turn: there must be none of them, or one of mine and one of theirs, and so on.
     * @return null when that cannot be told: lines are gone, or there are too many new ones
     */
    fun isMine(layout: BoxLayout, before: Set<Int>, now: Set<Int>): Boolean? {
        if (!now.containsAll(before)) return null
        val added = (now - before).toIntArray()
        if (added.size > MOST) return null
        // For each set of new lines, in any order that gives it: 1 when it can be my turn, 2 when it can be theirs.
        val turns = ByteArray(1 shl added.size)
        turns[0] = 1
        for (set in turns.indices) {
            val turn = turns[set].toInt()
            if (turn == 0) continue
            fun isThere(line: Int) = line in before || added.indexOf(line).let { it >= 0 && set shr it and 1 != 0 }
            for (i in added.indices) {
                if (set shr i and 1 != 0) continue
                val line = added[i]
                val closes = layout.sides[line].any { box -> box >= 0 && layout.around[box].all { it == line || isThere(it) } }
                val next = set or (1 shl i)
                turns[next] = (turns[next].toInt() or if (closes) turn else (turn shl 1 and 2) or (turn shr 1)).toByte()
            }
        }
        return turns.last().toInt() and 1 != 0
    }

    private const val MOST = 12
}
