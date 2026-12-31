package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun knowsTheCourseUnderTheTurnBubble() {
        val at = Pt(200f, 500f)
        fun picture(isOther: Boolean = false, opponent: Pt = Pt(80f, 300f)) = course().apply {
            paint(brick) { x, y -> x in 120f..260f && y in 455f..470f } // hidden by the bubble
            if (isOther) paint(carpet) { x, y -> x in 12f..348f && y in 520f..680f }
            paint(argb(240, 60, 40)) { x, y -> hypot(x - opponent.x, y - opponent.y) <= 6f }
            ball(at)
        }
        fun Canvas.announce() = apply {
            paint(argb(250, 240, 160)) { x, y -> hypot(x - at.x, y - at.y) in 7f..18f }
            paint(white) { x, y -> x in 136f..264f && y in 442f..474f }
            paint(argb(29, 135, 229)) { x, y -> x in 122f..278f && y in 450f..465f && (x.toInt() / 5) % 2 == 0 }
        }
        val now = picture(opponent = Pt(90f, 340f)).announce().frame
        val arena = SceneDetector.findArena(now)!!
        val clear = SceneDetector.withoutBubble(now, picture().frame, arena, at)!!
        val wanted = SceneDetector.detect(picture(opponent = Pt(90f, 340f)).frame, purple)!!
        val scene = SceneDetector.detect(clear, purple)!!
        assertTrue(wanted.walls.contentEquals(scene.walls))
        assertTrue(wanted.obstacles.contentEquals(scene.obstacles))
        assertEquals(wanted.ball, scene.ball)
        assertNull(SceneDetector.withoutBubble(now, picture(isOther = true).frame, arena, at))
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

    /** What the game draws around the ball of the player whose turn it is, as measured on real screenshots. */
    private fun Canvas.halo(at: Pt) {
        val inner = floatArrayOf(0f, 0.04f, 0.09f, 0.16f, 0.27f, 0.34f, 0.46f) // from 9 pixels on
        val outer = floatArrayOf(0.47f, 0.3f, 0.19f, 0.11f, 0.05f, 0.03f, 0f, 0f) // from 19 pixels on
        for (i in pixels.indices) {
            val r = hypot(i % w + 0.5f - at.x, i / w + 0.5f - at.y)
            if (r < 9f || r >= 25f) continue
            fun of(table: FloatArray, from: Float) = (r - from).toInt().let { table[it] + (table[it + 1] - table[it]) * (r - from - it) }
            val glow = if (r < 15f) of(inner, 9f) else if (r > 19f) of(outer, 19f) else 0f
            val c = pixels[i]
            fun mix(under: Int, over: Int, part: Float) = (under + part * (over - under)).toInt()
            pixels[i] = if (r in 15f..19f) argb(250, 250, 215)
            else argb(mix(c.red, 255, glow), mix(c.green, 241, glow), mix(c.blue, 78, glow))
        }
    }

    @Test
    fun theHaloAroundTheBallIsNotAnObstacle() {
        val ice = argb(196, 227, 245)
        val pink = argb(238, 181, 196)
        // In the open, next to walls, in a corner, and on several grounds.
        for (at in listOf(Pt(200f, 500f), Pt(26f, 500f), Pt(333f, 672f), Pt(100f, 330f), Pt(203f, 226f), Pt(150f, 420f))) {
            fun picture() = course().apply {
                paint(ice) { x, y -> y in 300f..600f && x in 12f..348f }
                paint(pink) { x, y -> hypot(x - 100f, y - 420f) < 45f }
                paint(brick) { x, y -> x in 205f..300f && y in 480f..488f }
                paint(argb(130, 60, 50)) { x, y -> x in 76f..88f && y in 322f..350f } // a tree
            }
            val wanted = SceneDetector.detect(picture().apply { ball(at) }.frame, purple)!!
            val scene = SceneDetector.detect(picture().apply { halo(at); ball(at) }.frame, purple)!!
            assertEquals("$at", wanted.ball!!.x, scene.ball!!.x, 0.6f)
            assertEquals("$at", wanted.ball!!.y, scene.ball!!.y, 0.6f)
            fun differences(a: BooleanArray, b: BooleanArray) = a.indices.count { a[it] != b[it] }
            val grounds = wanted.grounds.indices.count { !wanted.walls[it] && wanted.grounds[it] != scene.grounds[it] }
            val summary = "$at: ${differences(wanted.obstacles, scene.obstacles)}, ${differences(wanted.walls, scene.walls)}, $grounds"
            assertTrue(summary, differences(wanted.obstacles, scene.obstacles) < 60)
            assertTrue(summary, differences(wanted.walls, scene.walls) < 60)
            assertTrue(summary, grounds < 60)
        }
    }

    @Test
    fun knowsEachGround() {
        val picture = course().apply {
            paint(argb(196, 227, 245)) { x, y -> y in 350f..688f && x in 12f..348f }
            paint(white) { x, y -> y in 360f..680f && x in 20f..340f && abs(x % 20 - 10) + abs(y % 20 - 10) < 4 }
            paint(argb(238, 181, 196)) { x, y -> hypot(x - 90f, y - 450f) < 40f }
            paint(white) { x, y -> x in 70f..110f && y in 445f..450f }
            paint(argb(228, 196, 120)) { x, y -> hypot(x - 250f, y - 470f) < 60f }
            paint(argb(130, 60, 50)) { x, y -> x in 120f..140f && y in 240f..270f } // a tree
            ball(Pt(200f, 640f))
        }
        val scene = SceneDetector.detect(picture.frame, purple)!!
        assertEquals(Ground.GRASS, scene.groundAt(Pt(60f, 260f)))
        assertEquals(Ground.GRASS, scene.groundAt(Pt(130f, 255f)))
        assertEquals(Ground.ICE, scene.groundAt(scene.ball!!))
        assertEquals(Ground.ICE, scene.groundAt(Pt(50f, 610f))) // a white mark
        assertEquals(Ground.PINK, scene.groundAt(Pt(90f, 430f)))
        assertEquals(Ground.PINK, scene.groundAt(Pt(90f, 447f)))
        assertEquals(Ground.SAND, scene.groundAt(Pt(250f, 470f)))
        assertTrue(scene.obstacles[255 * 360 + 130])
        assertFalse(scene.obstacles[470 * 360 + 250])
    }

    @Test
    fun foamIsNoBridge() {
        val picture = course().apply {
            paint(argb(196, 227, 245)) { x, y -> y in 212f..688f && x in 12f..348f }
            paint(argb(29, 165, 251)) { x, y -> x in 160f..180f && (y < 420f || y > 460f) && y in 212f..688f }
            paint(argb(107, 204, 255)) { x, y -> x in 160f..180f && y in 500f..520f }
            // From one bank to the other, with the colors in between that a smaller picture has.
            paint(argb(185, 228, 248)) { x, y -> x in 159f..181f && y in 299f..312f }
            paint(white) { x, y -> x in 159f..181f && y in 300f..311f }
            ball(Pt(80f, 640f))
        }
        val scene = SceneDetector.detect(picture.frame, purple)!!
        for (y in 214..686) {
            val isDry = y in 420..459
            assertEquals("$y", !isDry, (150..190).any { scene.water[y * 360 + it] })
        }
        assertEquals(0, scene.obstacles.count { it })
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
