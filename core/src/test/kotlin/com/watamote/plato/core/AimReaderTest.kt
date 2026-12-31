package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class AimReaderTest {
    private val ice = argb(196, 227, 245)
    private val white = argb(255, 255, 255)
    private val ball = Pt(180f, 500f)
    private val scale = ArrowScale()

    /** Ice with its rows of white diamonds. */
    private fun ice() = IntArray(360 * 780) {
        val x = it % 360
        val y = it / 360
        if (abs(x % 22 - 11) + abs(y % 27 - 13) <= 3) white else ice
    }

    private fun IntArray.band(angle: Float, from: Float, to: Float, side: Float, halfWidth: (Float) -> Float, color: Int) {
        val c = cos(angle)
        val d = sin(angle)
        for (y in 0 until size / 360) for (x in 0 until 360) {
            val dx = x + 0.5f - ball.x
            val dy = y + 0.5f - ball.y
            val t = dx * c + dy * d
            if (t in from..to && abs(-dx * d + dy * c - side) <= halfWidth(t)) this[y * 360 + x] = color
        }
    }

    /** The white arrow of the game, with the shape seen on a screenshot. */
    private fun IntArray.arrow(angle: Float, percent: Float) {
        val tip = scale.tip(percent)
        band(angle, 12f, tip, 0f, { minOf(3.2f, (tip - it) * 0.43f) }, white)
    }

    /** What we draw around the place where the arrow should be. */
    private fun IntArray.guide(angle: Float, percent: Float) {
        val target = scale.tip(percent)
        for ((from, to) in listOf(14f to target - 13f, target + 13f to 152f)) for (side in listOf(-7.5f, 7.5f)) {
            band(angle, from, to, side, { 1.5f }, argb(30, 30, 30))
            band(angle, from, to, side, { 0.9f }, AimReader.GUIDE_COLOR)
        }
        for (side in listOf(-11f, 11f)) band(angle, target - 7f, target + 7f, side, { 2.7f }, argb(255, 0, 160))
        band(angle, 152f, 260f, 0f, { 2.7f }, AimReader.GUIDE_COLOR)
    }

    @Test
    fun readsAngleAndStrength() {
        for (degrees in listOf(-90, -55, 0, 33, 128, 200)) for (percent in listOf(5f, 8f, 12f, 40f, 69f, 100f)) {
            val angle = degrees * PI.toFloat() / 180
            val pixels = ice().apply { arrow(angle, percent) }
            val aim = AimReader.read(Frame(360, 780, pixels), ball)
            assertNotNull("$degrees deg $percent %", aim)
            val off = (aim!!.angle - angle).let { it - 2 * PI.toFloat() * Math.round(it / (2 * PI)) }
            // A short arrow gives a rougher angle.
            assertEquals("$degrees deg $percent %", 0f, off * 180 / PI.toFloat(), if (percent < 20f) 5f else 1.2f)
            assertEquals("$degrees deg $percent %", percent, scale.percent(aim.tip), 2f)
            assertFalse("$degrees deg $percent %", aim.isCut)
        }
    }

    @Test
    fun ourOwnGuideDoesNotDisturbIt() {
        val errors = ArrayList<Float>()
        for (degrees in listOf(-50, 117, 0)) for (offset in listOf(0f, 1f, 2f, 4f, 15f, 40f)) for (percent in listOf(8f, 20f, 43f, 60f, 95f)) {
            val angle = degrees * PI.toFloat() / 180
            for (wanted in listOf(percent, 30f, 70f)) {
                val case = "$percent % at $degrees deg, guide for $wanted % $offset deg away"
                val pixels = ice().apply {
                    arrow(angle, percent)
                    guide(angle + offset * PI.toFloat() / 180, wanted)
                }
                val aim = AimReader.read(Frame(360, 780, pixels), ball)
                assertNotNull(case, aim)
                assertEquals(case, degrees.toFloat(), aim!!.angle * 180 / PI.toFloat(), if (percent < 30f) 5f else 1.5f)
                // The tip can be right under the side of the ring, or next to the line that starts after a full arrow.
                assertEquals(case, percent, scale.percent(aim.tip), 3.5f)
                errors += abs(scale.percent(aim.tip) - percent)
            }
        }
        errors.sort()
        assertTrue("usual error ${errors[errors.size / 2]} %", errors[errors.size / 2] < 0.8f)
    }

    @Test
    fun knowsWhenTheScreenCutsTheArrow() {
        for (degrees in listOf(-28, 0, 152, 180)) for (percent in listOf(25f, 60f, 100f)) for (margin in listOf(30, 60, 90)) {
            val angle = degrees * PI.toFloat() / 180
            val left = if (abs(degrees) > 90) (ball.x - margin).toInt() else 0
            val right = if (abs(degrees) > 90) 360 else (ball.x + margin).toInt()
            val whole = ice().apply { arrow(angle, percent) }
            val part = IntArray((right - left) * 780) { whole[it / (right - left) * 360 + left + it % (right - left)] }
            val seen = AimReader.read(Frame(right - left, 780, part), Pt(ball.x - left, ball.y))
            val case = "$percent % at $degrees deg, $margin px from the edge"
            assertNotNull(case, seen)
            val room = margin / abs(cos(angle))
            assertEquals(case, scale.tip(percent) > room - 5, seen!!.isCut)
            if (seen.isCut) assertEquals(case, room, seen.tip, 4f)
        }
    }

    @Test
    fun seesNothingWhenThePlayerIsNotAiming() {
        for (dx in 0 until 22) for (dy in 0 until 27) assertNull(AimReader.read(Frame(360, 780, ice()), Pt(ball.x + dx, ball.y + dy)))
    }
}
