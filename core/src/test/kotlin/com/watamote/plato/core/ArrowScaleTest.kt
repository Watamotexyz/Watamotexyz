package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ArrowScaleTest {
    private fun arrow(tip: Float, isCut: Boolean = false) = Arrow(0f, tip, isCut)

    /** The player pulls back from nothing to [last] percent, seen from time to time. */
    private fun pull(scale: ArrowScale, last: Int, random: Random, tip: (Int) -> Float) {
        for (percent in 4..last step 3) scale.aim(arrow(tip(percent) + random.nextFloat() - 0.5f), percent)
    }

    @Test
    fun onePullIsEnoughToKnowTheRealLength() {
        for ((start, slope) in listOf(12f to 1.425f, 17.7f to 1.342f, 22f to 1.28f)) {
            val scale = ArrowScale()
            pull(scale, 40, Random(1)) { start + slope * it }
            val reloaded = ArrowScale.load(scale.save())
            for (percent in listOf(5f, 20f, 40f, 70f, 100f)) {
                assertEquals("$start + $slope x $percent", start + slope * percent, reloaded.tip(percent), if (percent <= 40) 1.2f else 3f)
            }
        }
    }

    @Test
    fun aNumberReadWrongChangesLittle() {
        val scale = ArrowScale()
        pull(scale, 60, Random(2)) { 13f + 1.41f * it }
        for ((written, real) in listOf(8 to 18, 63 to 53, 30 to 39)) scale.aim(arrow(13f + 1.41f * real), written)
        for (percent in listOf(8f, 30f, 60f)) assertEquals(13f + 1.41f * percent, scale.tip(percent), 1.5f)
    }

    @Test
    fun theWrittenNumberWinsWhenTheArrowLeavesTheScreen() {
        val scale = ArrowScale()
        assertEquals(100f, scale.aim(arrow(90f, isCut = true), 100).percent, 0f)
        assertTrue(scale.aim(arrow(90f, isCut = true), 100).sure)
        assertFalse(scale.aim(arrow(90f, isCut = true), null).sure)
        // Less than what is seen of it: not read right.
        assertFalse(scale.aim(arrow(130f, isCut = true), 8).sure)
        assertEquals(0, scale.known)
    }
}
