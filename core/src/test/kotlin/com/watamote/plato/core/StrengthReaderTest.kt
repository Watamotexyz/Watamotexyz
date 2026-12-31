package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class StrengthReaderTest {
    private fun picture(name: String) = ImageIO.read(javaClass.getResource("/$name")!!)

    /** The strengths written on the pieces of courses of strengths.png, 100 x 60 pixels each. */
    private val written = listOf(
        1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 15, 17, 20, 23, 25, 28, 30, 34,
        38, 40, 41, 46, 49, 50, 53, 56, 60, 67, 69, 72, 75, 79, 80, 83, 86, 94, 99, 100
    )

    @Test
    fun readsTheRealGame() {
        // Cut out of a screenshot of 720 pixels, around the ball.
        val image = picture("aiming_69.png")
        val sharp = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
        val ball = Pt(60.5f, 60.5f)
        assertEquals(69, StrengthReader.read(sharp, 2f, ball, -55.2f * PI.toFloat() / 180))
        // Nothing is written on the other sides.
        for (degrees in listOf(40, 125, 200)) assertNull(StrengthReader.read(sharp, 2f, ball, degrees * PI.toFloat() / 180))
    }

    @Test
    fun readsEveryNumber() {
        val sheet = picture("strengths.png")
        var unread = 0
        for ((i, number) in written.withIndex()) {
            val sharp = Frame(100, 60, sheet.getRGB(i % 8 * 100, i / 8 * 60, 100, 60, null, 0, 100))
            for (direction in 0 until 8) {
                val random = Random(100 * i + direction)
                val angle = direction * PI.toFloat() / 4
                // The ball and the direction are not known exactly.
                val ball = Pt(50 + 36 * cos(angle) + random.nextFloat() - 0.5f, 30 + 36 * sin(angle) + random.nextFloat() - 0.5f)
                val read = StrengthReader.read(sharp, 2f, ball, angle + random.nextFloat() * 0.1f - 0.05f)
                if (read == null) unread++ else assertEquals("arrow towards ${45 * direction} deg", number, read)
            }
        }
        assertTrue("$unread of ${8 * written.size} not read", unread <= written.size * 8 / 25)
    }
}
