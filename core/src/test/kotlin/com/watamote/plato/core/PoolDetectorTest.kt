package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/** The name of another game that is taken for this one. */
internal fun otherGame(frame: Frame): String? = when {
    FourDetector.findGrid(frame) != null -> "four in a row"
    BoxDetector.findGrid(frame) != null -> "boxes"
    WordDetector.find(frame) != null -> "words"
    BankrollDetector.findGrid(frame) != null -> "bankroll"
    SceneDetector.findArena(frame) != null -> "golf"
    else -> null
}

class PoolDetectorTest {
    private val sizes = listOf(720 to 1640, 1080 to 2400, 1440 to 3120)

    /** The sharp image of the table, and where the table is in it. */
    private fun sharp(pixels: IntArray, width: Int, height: Int): Pair<Frame, PoolPlace>? {
        val frame = Frame.downscale(pixels, width, height)
        val found = PoolDetector.find(frame) ?: return null
        val scale = width / 360f
        val area = found.area(frame.width, frame.height)
        val part = Reduction(width, height).onScreen(area)
        val image = Frame(part.width, part.height, IntArray(part.width * part.height) { pixels[(part.top + it / part.width) * width + part.left + it % part.width] })
        return image to found.inside(area, scale)
    }

    private fun table(random: Random, count: Int) = PoolBalls().apply {
        for (b in (1..15).shuffled(random).take(count) + 0) while (b !in this) {
            val x = 14 + random.nextFloat() * 415
            val y = 14 + random.nextFloat() * 856
            if (isFree(x, y, margin = 0.3f)) put(b, x, y)
        }
    }

    @Test
    fun readsBallsOfEveryKind() {
        val random = Random(3)
        var wrong = 0
        var all = 0
        var worst = 0f
        for (i in 0 until 24) {
            val (w, h) = sizes[i % 3]
            val balls = table(random, listOf(15, 9, 4)[i / 3 % 3])
            val felt = listOf(Color(62, 128, 54), Color(40, 90, 150), Color(120, 45, 60), Color(85, 85, 95))[i / 6]
            val picture = PoolPicture(w, h, felt, random).table(power = if (i % 2 == 0) 0f else 0.5f, message = i % 4 == 0).balls(balls)
            val (image, rough) = sharp(picture.pixels(), w, h) ?: throw AssertionError("no table in picture $i")
            val scene = PoolDetector.read(image, rough)
            assertNotNull("picture $i", scene)
            assertEquals("power $i", if (i % 2 == 0) 0f else 0.5f, scene!!.power!!, 0.01f)
            assertEquals("in hand $i", i % 4 == 0, scene.inHand)
            for (b in 0..15) if (b in balls) {
                all++
                val near = (0..15).filter { it in scene.balls }.minByOrNull { hypot(scene.balls.x[it] - balls.x[b], scene.balls.y[it] - balls.y[b]) }
                if (near != b) wrong++.also { println("picture $i ($w, $felt): $b read as $near") }
                if (near != null) worst = maxOf(worst, hypot(scene.balls.x[near] - balls.x[b], scene.balls.y[near] - balls.y[b]))
            }
            assertEquals("picture $i", Integer.bitCount(balls.present), Integer.bitCount(scene.balls.present))
        }
        println("$wrong of $all balls misread, $worst units away at most")
        assertTrue(wrong <= all / 50)
        assertTrue(worst < 0.5f)
    }

    @Test
    fun followsTheLineOfTheGame() {
        val random = Random(8)
        var worst = 0.0
        var sum = 0.0
        var count = 0
        for (i in 0 until 60) {
            val (w, h) = sizes[i % 2]
            val x = 60 + random.nextFloat() * 320
            val y = 400 + random.nextFloat() * 420
            val angle = (-PI / 2 + (random.nextFloat() - 0.5) * 1.2).toFloat()
            val run = 60 + random.nextFloat() * (minOf(y / abs(kotlin.math.sin(angle)), 400f) - 70)
            val picture = PoolPicture(w, h, random = random).table().balls(PoolBalls().apply { put(0, x, y) }).aim(x, y, angle, run)
            // Our own drawing is on the screen too, more or less at the same place.
            val off = listOf(0f, 0.003f, -0.01f, 0.02f, -0.05f, 0.2f)[i % 6]
            if (i % 12 < 6) picture.advice(x, y, angle + off, run * if (i % 4 == 0) 1f else 0.9f)
            val (image, rough) = sharp(picture.pixels(), w, h)!!
            val place = PoolDetector.read(image, rough)!!.place
            val (aim, power) = PoolDetector.watch(image, place, x, y)
            assertNotNull("picture $i", aim)
            assertNotNull("picture $i", power)
            assertTrue(PoolDetector.isCueAt(image, place, x, y))
            val error = Math.toDegrees(abs(turnFrom(angle, aim!!.angle)).toDouble())
            if (error > 0.15) println("picture $i: $error degrees, run $run, off $off")
            worst = maxOf(worst, error)
            sum += error
            count++
        }
        println("direction read to ${sum / count} degrees on average, $worst at most")
        assertTrue(worst < 0.5)
        assertTrue(sum / count < 0.1)
    }

    @Test
    fun nothingElseIsATable() {
        // The pictures of the rules show the upper half of a table.
        val picture = PoolPicture(720, 1640).table().balls(PoolTableTest.rack())
        val small = java.awt.image.BufferedImage(720, 1640, java.awt.image.BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply {
                color = Color(17, 17, 17)
                fillRect(0, 0, 720, 1640)
                drawImage(picture.image.getSubimage(85, 380, 550, 560), 40, 640, 480, 490, null)
            }
        }
        val pixels = IntArray(720 * 1640).also { small.getRGB(0, 0, 720, 1640, it, 0, 720) }
        assertNull(PoolDetector.find(Frame.downscale(pixels, 720, 1640)))
        val frame = Frame.downscale(picture.pixels(), 720, 1640)
        assertNotNull(PoolDetector.find(frame))
        assertNull(otherGame(frame))
        // Nobody has a power bar while the other one plays.
        val theirs = PoolPicture(720, 1640).table(mine = false).balls(PoolTableTest.spread())
        val (image, rough) = sharp(theirs.pixels(), 720, 1640)!!
        assertNull(PoolDetector.read(image, rough)!!.power)
        assertTrue(PoolReferee.isRack(PoolTableTest.rack()))
    }
}
