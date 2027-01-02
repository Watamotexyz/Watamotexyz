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
        assertEquals(Ending.HOLE, plan.ending)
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
        assertNeverInWalls(scene, plan.next)
    }

    /** A course described directly, without going through the detector. */
    private fun scene(
        ball: Pt, hole: Pt, portals: List<Pt> = emptyList(), pushes: List<Pt> = emptyList(),
        carpet: (x: Int, y: Int) -> Int = { _, _ -> 0 }, ground: (x: Int, y: Int) -> Ground = { _, _ -> Ground.GRASS },
        wall: (x: Int, y: Int) -> Boolean = { _, _ -> false }
    ): Scene {
        val w = 360
        val h = 780
        val walls = BooleanArray(w * h) {
            val x = it % w
            val y = it / w
            x < 12 || x >= 348 || y < 212 || y >= 688 || wall(x, y)
        }
        val arena = Blob(IntArray(0), 0, 200, 359, 699, Pt(180f, 450f))
        return Scene(
            w, h, arena, walls, BooleanArray(w * h), BooleanArray(w * h),
            ByteArray(w * h) { carpet(it % w, it / w).toByte() }, pushes, portals, listOf(hole),
            ball, 6f, purple, ByteArray(w * h) { ground(it % w, it / w).ordinal.toByte() }
        )
    }

    private fun firstLeg(plan: Plan) = plan.shot[0] to plan.shot[1]

    @Test
    fun aimsUpstreamOfAnArrowCarpet() {
        val still = scene(Pt(180f, 620f), Pt(180f, 280f))
        val pushedRight = scene(
            Pt(180f, 620f), Pt(180f, 280f), pushes = listOf(Pt(1f, 0f)), carpet = { _, y -> if (y in 380..520) 1 else 0 }
        )
        val (a, b) = firstLeg(ShotPlanner.plan(still)!!)
        assertEquals(a.x, b.x, 4f)
        val power = PowerModel().apply { repeat(3) { learnBelt(7f) } }
        val plan = ShotPlanner.plan(pushedRight, power)!!
        assertEquals(Ending.HOLE, plan.ending)
        val (c, d) = firstLeg(plan)
        val sideways = (d.x - c.x) / (c.y - d.y)
        assertTrue("must aim to the left of the hole: ${plan.shot}", sideways < -0.03f)
        assertTrue(plan.uncertainFrom >= 0)
    }

    @Test
    fun letsACarpetCarryTheBall() {
        // The hole hides behind a wall; only the carpet leads there without a rebound.
        val s = scene(
            Pt(60f, 620f), Pt(300f, 260f), pushes = listOf(Pt(0f, -1f)),
            carpet = { x, y -> if (x in 280..320 && y in 300..640) 1 else 0 }, wall = { x, y -> y in 440..452 && x < 270 }
        )
        val plan = ShotPlanner.plan(s)!!
        assertNeverInWalls(s, plan.shot)
        assertTrue("ends far below the wall: ${plan.shot.last()}", plan.shot.last().y < 440f)
    }

    @Test
    fun takesThePortalWhenNothingElseLeadsToTheHole() {
        val s = scene(
            Pt(90f, 600f), Pt(270f, 300f), portals = listOf(Pt(90f, 260f), Pt(270f, 600f)), wall = { x, _ -> x in 174..186 }
        )
        val plan = ShotPlanner.plan(s)!!
        assertEquals(Ending.PORTAL, plan.ending)
        assertEquals(Pt(90f, 260f), plan.shot.last())
        assertEquals(Pt(270f, 600f), plan.exit)
        assertEquals(Pt(270f, 300f), plan.next.last())
    }

    @Test
    fun aTapIsNotEnoughButFullForceIsTooMuch() {
        val power = PowerModel()
        for (distance in listOf(60f, 100f, 200f, 300f, 400f)) {
            val plan = ShotPlanner.plan(scene(Pt(180f, 660f), Pt(180f, 660f - distance)), power)!!
            assertEquals(Ending.HOLE, plan.ending)
            val justEnough = power.percentFor(Ground.GRASS, distance - 6.5f)
            assertTrue("$distance: ${plan.percent} instead of $justEnough", plan.percent in justEnough * 1.03f..justEnough * 1.4f)
        }
    }

    @Test
    fun slowGroundsOnTheWayNeedAStrongerShot() {
        val power = PowerModel()
        fun percent(ground: (x: Int, y: Int) -> Ground) =
            ShotPlanner.plan(scene(Pt(180f, 640f), Pt(180f, 340f), ground = ground), power)!!.also { assertEquals(Ending.HOLE, it.ending) }.percent
        val ice = percent { _, _ -> Ground.ICE }
        val half = percent { _, y -> if (y in 440..540) Ground.GRASS else Ground.ICE }
        val grass = percent { _, _ -> Ground.GRASS }
        assertTrue("$ice $half $grass", ice * 1.1f < half && half * 1.1f < grass)
    }

    @Test
    fun theWayBackIsAsLongAsTheWay() {
        // A shot that is only just possible at full strength, over three grounds.
        val power = PowerModel()
        val s = scene(Pt(60f, 660f), Pt(60f, 230f), ground = { _, y -> if (y > 560) Ground.GRASS else if (y > 330) Ground.ICE else Ground.PINK })
        val plan = ShotPlanner.plan(s, power)!!
        assertTrue("${plan.ending} ${plan.percent}", plan.percent <= 100f)
        assertNeverInWalls(s, plan.shot)
    }

    @Test
    fun carpetSpeedIsLearnedFromRealShots() {
        val s = scene(
            Pt(180f, 620f), Pt(60f, 240f), pushes = listOf(Pt(1f, 0f)), carpet = { _, y -> if (y in 380..520) 1 else 0 }
        )
        val up = -Math.PI.toFloat() / 2
        val power = PowerModel()
        val percent = power.percentFor(Ground.GRASS, 390f)
        val slow = ShotPlanner.belt(s, up, percent, Pt(195f, 230f), power)!!
        val fast = ShotPlanner.belt(s, up, percent, Pt(240f, 230f), power)!!
        assertTrue("$slow $fast", slow < fast)
    }

    @Test
    fun aBallThatLosesSpeedOnWallsNeedsAStrongerShot() {
        // The way around the first wall goes through a rebound on the second one.
        val s = scene(Pt(60f, 500f), Pt(60f, 360f), wall = { x, y -> y in 425..435 && x < 120 || x > 206 })
        fun plan(rebound: Float): Plan {
            val law = PowerModel().law(Ground.GRASS)
            val power = PowerModel()
            repeat(8) { power.learn(PowerModel.Shot(Ground.GRASS, 50f, 400f, law, rebound, 0.05f)) }
            return ShotPlanner.plan(s, power)!!
        }
        val usual = plan(1f)
        val harder = plan(0.6f)
        assertEquals(Ending.HOLE, usual.ending)
        assertEquals(Ending.HOLE, harder.ending)
        assertTrue("${usual.percent} ${harder.percent}", harder.percent > usual.percent * 1.15f)
    }

    @Test
    fun turnPillGivesBadgeColor() {
        val course = Course().apply {
            rect(235, 84, 280, 105, argb(16, 128, 232))
            for (x in listOf(235, 280)) disk(x, 94, 10, argb(16, 128, 232))
            disk(277, 67, 10, purple)
        }
        val turn = SceneDetector.detectTurn(course.frame)
        assertNotNull(turn)
        assertTrue(SceneDetector.sameBallColor(turn!!.ballColor!!, purple))
    }
}
