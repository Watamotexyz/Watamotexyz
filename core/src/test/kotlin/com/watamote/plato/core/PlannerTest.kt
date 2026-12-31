package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class PlannerTest {
    private val brick = argb(214, 133, 42)
    private val grass = argb(133, 184, 21)
    private val dark = argb(56, 50, 54)
    private val red = argb(220, 50, 40)
    private val purple = argb(170, 34, 220)

    private inner class Course {
        val w = 360
        val h = 780
        val pixels = IntArray(w * h) { argb(94, 128, 15) }

        init {
            rect(0, 200, 360, 700, brick)
            rect(12, 212, 348, 688, grass)
        }

        fun rect(x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
            for (y in y0 until y1) for (x in x0 until x1) pixels[y * w + x] = color
        }

        fun disk(cx: Int, cy: Int, r: Int, color: Int) {
            for (y in cy - r..cy + r) for (x in cx - r..cx + r) {
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) pixels[y * w + x] = color
            }
        }

        fun hole(cx: Int, cy: Int) {
            disk(cx, cy, 8, dark)
            rect(cx + 2, cy - 24, cx + 14, cy - 14, red)
        }

        fun ball(cx: Int, cy: Int) = disk(cx, cy, 6, purple)

        val frame get() = Frame(w, h, pixels)
    }

    private fun assertNeverInWalls(scene: Scene, path: List<Pt>) {
        for ((a, b) in path.zipWithNext()) {
            val steps = hypot(b.x - a.x, b.y - a.y).toInt() + 1
            for (i in 0..steps) {
                val x = (a.x + (b.x - a.x) * i / steps).toInt()
                val y = (a.y + (b.y - a.y) * i / steps).toInt()
                assertFalse("path crosses a wall at $x,$y", scene.walls[y * scene.width + x])
            }
        }
    }

    @Test
    fun openCourseSinksDirectly() {
        val course = Course().apply {
            hole(180, 280)
            ball(120, 600)
        }
        val scene = SceneDetector.detect(course.frame, purple)!!
        assertEquals(1, scene.holes.size)
        val plan = ShotPlanner.plan(scene)!!
        assertTrue(plan.sinks)
        assertEquals(0, plan.bounces)
    }

    @Test
    fun wallBetweenBallAndHoleIsNeverCrossed() {
        val course = Course().apply {
            rect(12, 440, 270, 456, brick)
            hole(80, 280)
            ball(80, 620)
        }
        val scene = SceneDetector.detect(course.frame, purple)!!
        val plan = ShotPlanner.plan(scene)!!
        assertNeverInWalls(scene, plan.shot)
        assertNeverInWalls(scene, plan.route)
        assertTrue("must bounce or route around", plan.bounces > 0 || plan.route.size > 2 || plan.sinks)
    }

    @Test
    fun turnPillGivesBadgeColor() {
        val course = Course().apply {
            rect(225, 84, 290, 104, argb(16, 128, 232))
            disk(277, 67, 10, purple)
        }
        val turn = SceneDetector.detectTurn(course.frame)
        assertNotNull(turn)
        assertTrue(SceneDetector.sameBallColor(turn!!.ballColor!!, purple))
    }
}
