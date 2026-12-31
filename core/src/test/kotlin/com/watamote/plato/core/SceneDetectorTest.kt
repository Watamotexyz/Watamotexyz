package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Small drawings of what real mini golf screenshots contain. */
class SceneDetectorTest {
    private val brick = argb(214, 133, 42)
    private val grass = argb(133, 184, 21)
    private val carpet = argb(107, 146, 17)
    private val glyph = argb(186, 202, 140)
    private val white = argb(255, 255, 255)
    private val yellow = argb(255, 235, 40)
    private val purple = argb(187, 25, 255)

    private class Canvas(val w: Int = 360, val h: Int = 780) {
        val pixels = IntArray(w * h) { argb(94, 128, 15) }
        val frame get() = Frame(w, h, pixels)

        fun paint(color: Int, inside: (x: Float, y: Float) -> Boolean) = paint({ _, _ -> color }, inside)

        fun paint(color: (x: Float, y: Float) -> Int, inside: (x: Float, y: Float) -> Boolean) {
            for (i in pixels.indices) {
                val x = i % w + 0.5f
                val y = i / w + 0.5f
                if (inside(x, y)) pixels[i] = color(x, y)
            }
        }
    }

    private fun course() = Canvas().apply {
        paint(brick) { x, y -> y in 200f..700f }
        paint(grass) { x, y -> x in 12f..348f && y in 212f..688f }
    }

    private fun Canvas.ball(at: Pt, starAngle: Float? = null) {
        paint(purple) { x, y -> hypot(x - at.x, y - at.y) <= 6f }
        val star = if (starAngle == null) at else Pt(at.x + 4.5f * cos(starAngle), at.y + 4.5f * sin(starAngle))
        paint(yellow) { x, y -> hypot(x - star.x, y - star.y) <= 3.2f && hypot(x - at.x, y - at.y) <= 6f }
    }

    @Test
    fun findsTheBallWhereverItsStarIs() {
        val at = Pt(200f, 500f)
        for (star in listOf(null, 0f, 0.8f, 1.6f, 3f, 4.7f)) {
            val scene = SceneDetector.detect(course().apply { ball(at, star) }.frame, purple)!!
            assertNotNull("star at $star", scene.ball)
            assertEquals("star at $star", at.x, scene.ball!!.x, 1.2f)
            assertEquals("star at $star", at.y, scene.ball!!.y, 1.2f)
        }
    }

    @Test
    fun theAimingArrowIsNotAnObstacle() {
        val picture = course().apply {
            ball(Pt(200f, 500f))
            paint(white) { x, y -> x in 197f..203f && y in 380f..490f }
        }
        val scene = SceneDetector.detect(picture.frame, purple)!!
        assertEquals(0, scene.obstacles.count { it })
        assertEquals(0, (380..490).count { scene.walls[it * 360 + 200] })
    }

    @Test
    fun noticesTheTurnBubble() {
        val plain = course().apply { ball(Pt(200f, 500f)) }
        assertFalse(SceneDetector.isAnnouncing(plain.frame, SceneDetector.findArena(plain.frame)!!))
        plain.paint(white) { x, y -> x in 136f..264f && y in 452f..483f }
        plain.paint(argb(29, 135, 229)) { x, y -> x in 150f..250f && y in 460f..475f && (x.toInt() / 5) % 2 == 0 }
        assertTrue(SceneDetector.isAnnouncing(plain.frame, SceneDetector.findArena(plain.frame)!!))
    }

    @Test
    fun readsArrowCarpets() {
        for (degrees in listOf(0, 16, 90, 180, -69)) {
            val a = degrees * PI.toFloat() / 180
            val picture = course().apply {
                ball(Pt(200f, 640f))
                paint(carpet) { x, y -> x in 60f..180f && y in 300f..420f }
                // A shaft and a head pointing along the angle, every 20 pixels.
                paint(glyph) { x, y ->
                    if (x !in 64f..176f || y !in 304f..416f) return@paint false
                    val dx = (x - 60f) % 20f - 10f
                    val dy = (y - 300f) % 20f - 10f
                    val along = dx * cos(a) + dy * sin(a)
                    val side = abs(-dx * sin(a) + dy * cos(a))
                    along in -7f..0f && side <= 1.3f || along in 0f..5f && side <= 5f - along
                }
            }
            val scene = SceneDetector.detect(picture.frame, purple)!!
            assertEquals("$degrees", 1, scene.pushes.size)
            val push = scene.pushes[0]
            val off = atan2(push.y, push.x) - a
            assertEquals("$degrees", 0f, atan2(sin(off), cos(off)) * 180 / PI.toFloat(), 8f)
            assertEquals(1, scene.carpets[360 * 360 + 120].toInt())
            assertEquals(0, scene.carpets[600 * 360 + 120].toInt())
        }
    }

    @Test
    fun recognizesPortals() {
        val picture = course().apply {
            ball(Pt(200f, 640f))
            val at = Pt(100f, 320f)
            paint({ x, y ->
                val turn = ((atan2(y - at.y, x - at.x) + hypot(x - at.x, y - at.y) * 0.15f) / (2 * PI) + 2) % 1.0
                java.awt.Color.HSBtoRGB(turn.toFloat(), 0.9f, 0.95f)
            }) { x, y -> hypot(x - at.x, y - at.y) <= 13f }
            // A plain red candy of the same size is only an obstacle.
            paint(argb(200, 30, 60)) { x, y -> hypot(x - 250f, y - 320f) <= 13f }
        }
        val scene = SceneDetector.detect(picture.frame, purple)!!
        assertEquals(1, scene.portals.size)
        assertEquals(100f, scene.portals[0].x, 1.5f)
        assertEquals(320f, scene.portals[0].y, 1.5f)
        assertTrue(scene.obstacles[320 * 360 + 250])
        assertFalse(scene.obstacles[320 * 360 + 100])
    }
}
