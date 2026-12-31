package com.watamote.plato.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.stream.IntStream
import javax.imageio.ImageIO
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Whole games with an unsteady hand, against made-up physics the planner knows nothing about: how many
 * strokes does it take to get to the hole? With -Pplato.replay, also on the courses of real screenshots.
 */
class GolfGamesTest {
    /** Speeds in pixels per second for one percent. The ball loses heavier * (drag * speed + stop) every second. */
    private class World(
        val name: String, val push: Float, val drag: Float, val stop: Float, val grass: Float, val pink: Float,
        /** In percent, the speed from which the ball rolls over a hole. */
        val holeLimit: Float, val offset: Float = 0f
    ) {
        fun heavier(ground: Ground) = when (ground) {
            Ground.GRASS -> grass
            Ground.PINK -> pink
            else -> 1f
        }
    }

    private val worlds = listOf(
        World("as expected", 2.25f, 0.225f, 3.5f, grass = 1.67f, pink = 3f, holeLimit = 30f),
        World("slippery", 6f, 0.4f, 10f, grass = 2.5f, pink = 5f, holeLimit = 45f),
        World("slow", 8f, 1.6f, 20f, grass = 1.3f, pink = 2f, holeLimit = 20f),
        World("constant friction", 7f, 0.0001f, 420f, grass = 1.8f, pink = 3f, holeLimit = 30f, offset = 2f)
    )

    private class Stroke(val rest: Pt, val fell: Boolean, val isWet: Boolean, val track: RollTrack)

    private fun play(scene: Scene, world: World, angle: Float, percent: Float, seen: Aim, random: Random): Stroke {
        val from = scene.ball!!
        val track = RollTrack(scene, seen)
        var x = from.x
        var y = from.y
        var dx = cos(angle)
        var dy = sin(angle)
        var speed = (percent + world.offset) * world.push
        var time = 0f
        var next = 0f
        fun at(x: Float, y: Float) =
            y.toInt().coerceIn(0, scene.height - 1) * scene.width + x.toInt().coerceIn(0, scene.width - 1)
        fun look() {
            if (time < next) return
            next = time + 0.04f + random.nextFloat() * 0.02f
            track.add(time, Pt(x + random.nextFloat() * 0.8f - 0.4f, y + random.nextFloat() * 0.8f - 0.4f))
        }
        look()
        while (speed > 0f && time < 30f) {
            val dt = minOf(0.5f / speed, 0.01f)
            time += dt
            x += dx * speed * dt
            y += dy * speed * dt
            if (scene.walls[at(x + if (dx > 0) 6 else -6, y)]) {
                dx = -dx
                x += 2 * dx * speed * dt
            }
            if (scene.walls[at(x, y + if (dy > 0) 6 else -6)]) {
                dy = -dy
                y += 2 * dy * speed * dt
            }
            speed -= world.heavier(scene.groundAt(Pt(x, y))) * (world.drag * speed + world.stop) * dt
            if (scene.water[at(x, y)]) return Stroke(from, fell = false, isWet = true, track)
            val hole = scene.holes.firstOrNull { hypot(it.x - x, it.y - y) < 6.5f }
            if (hole != null && speed < world.holeLimit * world.push) return Stroke(hole, fell = true, isWet = false, track)
            look()
        }
        repeat(3) {
            time += 0.2f
            look()
        }
        return Stroke(Pt(x, y), fell = false, isWet = false, track)
    }

    /** The strokes of a few games in a row, learning from each of them. */
    private fun games(course: Scene, world: World, seed: Int): List<Int> {
        val random = Random(seed)
        fun mistake(size: Float) = (0 until 6).sumOf { random.nextDouble() - 0.5 }.toFloat() * 1.41f * size
        val power = PowerModel()
        return (0 until GAMES).map {
            var scene = course
            var strokes = 0
            val failures = ArrayList<Failure>()
            while (strokes < MOST) {
                val plan = ShotPlanner.plan(scene, power, failures) ?: return@map MOST
                val (from, to) = plan.shot
                val angle = atan2(to.y - from.y, to.x - from.x) + mistake(0.015f)
                val percent = (plan.percent + mistake(1f)).coerceIn(1f, 100f)
                val stroke = play(scene, world, angle, percent, Aim(angle + mistake(0.004f), percent + mistake(0.4f)), random)
                strokes++
                stroke.track.measure(power, isGone = stroke.fell)?.let { lesson ->
                    power.learn(lesson.told)
                    lesson.arrival?.let(power::learnArrival)
                }
                if (stroke.fell) break
                if (stroke.isWet) failures += Failure(angle, percent) else failures.clear()
                scene = Scene(
                    scene.width, scene.height, scene.arena, scene.walls, scene.obstacles, scene.water, scene.carpets, scene.pushes,
                    scene.portals, scene.holes, stroke.rest, scene.ballRadius, scene.ballColor, scene.grounds
                )
            }
            strokes
        }
    }

    /** A frozen river between the ball and the hole, with one ford far away from both. */
    private fun river(): Scene {
        val brick = argb(214, 133, 42)
        val ice = argb(196, 228, 245)
        val grass = argb(133, 184, 21)
        val water = argb(31, 166, 255)
        val pixels = IntArray(360 * 820) { i ->
            val x = i % 360
            val y = i / 360
            fun disk(cx: Int, cy: Int, r: Int) = (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r
            when {
                y !in 203..693 -> argb(94, 128, 15)
                x !in 12..347 || y !in 215..682 -> brick
                disk(74, 639, 6) -> argb(170, 34, 220)
                x in 218..229 && y in 584..594 -> argb(220, 50, 40)
                disk(216, 608, 8) -> argb(56, 50, 54)
                x in 152..170 && y !in 300..334 -> water
                disk(78, 640, 48) || disk(80, 470, 40) || disk(78, 320, 38) || disk(250, 612, 50) -> grass
                disk(100, 215, 40) || disk(340, 318, 30) -> argb(238, 180, 196)
                else -> ice
            }
        }
        return SceneDetector.detect(Frame(360, 820, pixels), argb(170, 34, 220))!!
    }

    @Test
    fun getsAcrossTheRiverWhateverThePhysics() {
        val course = river()
        val strokes = worlds.map { strokes(course, it, "river") }
        // Three are needed: to the ford, across it, and to the hole.
        assertTrue("strokes in a first game: ${strokes.map { it.first }}", strokes.map { it.first }.average() <= 3.7)
        assertTrue("strokes in later games: ${strokes.map { it.second }}", strokes.map { it.second }.average() <= 3.5)
    }

    @Test
    fun realCourses() {
        for (input in System.getProperty("plato.replay").orEmpty().split(",").filter { it.isNotBlank() }) {
            val (file, color) = input.split("@").let { File(it[0]) to it.getOrNull(1) }
            val image = ImageIO.read(file)
            val frame = Frame.downscale(image.getRGB(0, 0, image.width, image.height, null, 0, image.width), image.width, image.height)
            val ball = color?.let { it.toInt(16) or (0xff shl 24) } ?: SceneDetector.detectTurn(frame)?.ballColor
            val scene = SceneDetector.detect(frame, ball)
            if (scene?.ball == null || scene.holes.isEmpty()) continue
            for (world in worlds) strokes(scene, world, file.name)
        }
    }

    private fun strokes(course: Scene, world: World, name: String): Pair<Double, Double> {
        val all = IntStream.range(0, 8).parallel().mapToObj { games(course, world, it) }.toList()
        val first = all.map { it[0] }.average()
        val later = all.flatMap { it.drop(1) }.average()
        println("$name, ${world.name}: %.2f strokes in a first game, then %.2f".format(first, later))
        return first to later
    }

    private companion object {
        const val GAMES = 3
        const val MOST = 9
    }
}
