package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DraughtsTest {
    private fun count(b: DraughtsBoard, depth: Int): Long = if (depth == 0) 1 else b.moves().sumOf { count(b.after(it), depth - 1) }

    /** These numbers are well known, for both games. */
    @Test
    fun findsAllMoves() {
        for (isMine in listOf(true, false)) {
            assertEquals(listOf(7L, 49, 302, 1469, 7361, 36768, 179740), (1..7).map { count(DraughtsBoard.start(DraughtsRules.ENGLISH, isMine), it) })
            assertEquals(listOf(9L, 81, 658, 4265, 27117, 167140), (1..6).map { count(DraughtsBoard.start(DraughtsRules.INTERNATIONAL, isMine), it) })
        }
    }
}
