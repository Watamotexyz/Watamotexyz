package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class AimReaderTest {
    private val ice = argb(196, 227, 245)
    private val white = argb(255, 255, 255)
    private val ball = Pt(180f, 500f)

    /** Ice with its rows of white diamonds. */
    private fun ice() = IntArray(360 * 780) {
        val x = it % 360
        val y = it / 360
        if (abs(x % 22 - 11) + abs(y % 27 - 13) <= 3) white else ice
    }

    private fun IntArray.band(angle: Float, from: Float, to: Float, side: Float, halfWidth: (Float) -> Float, color: Int) {
        for (i in indices) {
            val dx = i % 360 + 0.5f - ball.x
            val dy = i / 360 + 0.5f - ball.y
            val t = dx * cos(angle) + dy * sin(angle)
            val s = -dx * sin(angle) + dy * cos(angle) - side
            if (t in from..to && abs(s) <= halfWidth(t)) this[i] = color
        }
    }

    /** The white arrow of the game, 6 px wide with a sharp tip. */
    private fun IntArray.arrow(angle: Float, percent: Float) {
        val tip = AimReader.tipDistance(percent)
        band(angle, 8f, tip, 0f, { minOf(3.2f, (tip - it) * 0.28f) }, white)
    }

    @Test
    fun readsAngleAndStrength() {
        for (degrees in listOf(-90, -55, 0, 33, 128, 200)) for (percent in listOf(12f, 40f, 69f, 100f)) {
            val angle = degrees * PI.toFloat() / 180
            val pixels = ice().apply { arrow(angle, percent) }
            val aim = AimReader.read(Frame(360, 780, pixels), ball)
            assertNotNull("$degrees deg $percent %", aim)
            val off = (aim!!.angle - angle).let { it - 2 * PI.toFloat() * Math.round(it / (2 * PI)) }
            // A short arrow gives a rougher angle.
            assertEquals("$degrees deg $percent %", 0f, off * 180 / PI.toFloat(), if (percent < 20f) 2.5f else 1.2f)
            assertEquals("$degrees deg $percent %", percent, aim.percent, 4f)
        }
    }

    @Test
    fun ourOwnGuideDoesNotDisturbIt() {
        for (offset in listOf(0f, 1f, 2f, 4f, 15f, 40f)) {
            val angle = -50 * PI.toFloat() / 180
            val guide = angle + offset * PI.toFloat() / 180
            val pixels = ice().apply {
                arrow(angle, 60f)
                band(guide, 14f, 260f, 0f, { 1f }, AimReader.GUIDE_COLOR)
            }
            val aim = AimReader.read(Frame(360, 780, pixels), ball)
            assertNotNull("guide $offset deg away", aim)
            assertEquals("guide $offset deg away", -50f, aim!!.angle * 180 / PI.toFloat(), 1.5f)
            assertEquals("guide $offset deg away", 60f, aim.percent, 5f)
        }
    }

    @Test
    fun seesNothingWhenThePlayerIsNotAiming() {
        assertNull(AimReader.read(Frame(360, 780, ice()), ball))
    }
}
