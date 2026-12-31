package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Shots played by made-up games, each with its own way of slowing the ball down. */
class RollTrackTest {
    /**
     * @param heavier how much more the ball slows down on each ground
     * @param slowDown speed after one image, from the speed before; pixels per second, 60 images per second
     */
    private class Game(
        val name: String, val speedPerPercent: Float, val rebound: Float, val exact: Boolean,
        val offset: Float = 0f, val heavier: Map<Ground, Int> = emptyMap(), val slowDown: (Float) -> Float
    ) {
        fun start(percent: Float) = (percent + offset) * speedPerPercent

        fun slowed(speed: Float, ground: Ground): Float {
            var v = speed
            repeat(heavier[ground] ?: 1) { v = slowDown(v) }
            return v
        }

        /** Distance rolled on open ground. */
        fun distance(percent: Float, ground: Ground = Ground.GRASS): Float {
            var v = start(percent)
            var sum = 0f
            while (v > 0f) {
                sum += v / 60
                v = slowed(v, ground)
            }
            return sum
        }
    }

    private val games = listOf(
        Game("drag, then a sudden stop", 9f, 1f, true) { v -> (v * 0.981f).let { if (it < 25f) 0f else it } },
        Game("drag, slow game", 5f, 1f, true) { v -> (v * 0.99f).let { if (it < 12f) 0f else it } },
        Game("constant friction", 11f, 1f, false) { v -> v - 480f / 60 },
        Game("both", 10f, 1f, false) { v -> v * 0.985f - 1.2f },
        Game("both, soft walls", 10f, 0.75f, true) { v -> v * 0.985f - 1.2f }
    )

    private val ball = Pt(180f, 600f)

    private fun scene(hole: Pt = Pt(300f, 260f), ground: (x: Int, y: Int) -> Ground = { _, _ -> Ground.GRASS }): Scene {
        val w = 360
        val h = 780
        val walls = BooleanArray(w * h) {
            val x = it % w
            val y = it / w
            x < 12 || x >= 348 || y < 212 || y >= 688
        }
        val arena = Blob(IntArray(0), 0, 200, 359, 699, Pt(180f, 450f))
        return Scene(
            w, h, arena, walls, BooleanArray(w * h), BooleanArray(w * h), ByteArray(w * h), emptyList(),
            emptyList(), listOf(hole), ball, 6f, argb(170, 34, 220), ByteArray(w * h) { ground(it % w, it / w).ordinal.toByte() }
        )
    }

    /**
     * Plays a shot and watches it like the app: a few images per second, positions a bit off.
     * @param still seconds without any image before the ball leaves: there is none while nothing changes
     */
    private fun watch(
        game: Game, percent: Float, angle: Float, imagesPerSecond: Int, random: Random, still: Float = 0f, scene: Scene = scene()
    ): RollTrack {
        val read = Aim(angle + random.nextFloat() * 0.02f - 0.01f, percent + random.nextFloat() * 1.6f - 0.8f)
        val track = RollTrack(scene, read)
        var x = ball.x
        var y = ball.y
        var dx = cos(angle)
        var dy = sin(angle)
        var v = game.start(percent)
        var next = 0f
        val release = random.nextFloat() / imagesPerSecond
        for (image in 0 until 60 * 20) {
            val time = image / 60f
            if (time > next) {
                next += (0.8f + 0.4f * random.nextFloat()) / imagesPerSecond
                fun noise() = random.nextFloat() * 0.8f - 0.4f
                track.add(if (time < release) time - still else time, Pt(x + noise(), y + noise()))
            }
            if (time < release) continue
            if (v <= 0f && time > next + 0.5f) break
            x += dx * v / 60
            y += dy * v / 60
            // The ball is 6 pixels wide on each side. Some games let it sink a bit into the wall.
            if (x < 18.3f && dx < 0 || x > 341.7f && dx > 0) {
                if (game.exact) x = 2 * (if (dx < 0) 18.3f else 341.7f) - x
                dx = -dx
                v *= game.rebound
            }
            if (y < 218.3f && dy < 0 || y > 681.7f && dy > 0) {
                if (game.exact) y = 2 * (if (dy < 0) 218.3f else 681.7f) - y
                dy = -dy
                v *= game.rebound
            }
            v = game.slowed(v, scene.groundAt(Pt(x, y)))
            if (v <= 0f && time > 15f) break
            if (v <= 0f && next < time) next = time
            if (v <= 0f) {
                track.add(time + 0.5f, Pt(x, y))
                break
            }
        }
        return track
    }

    @Test
    fun oneShotIsEnoughToKnowTheWeakerOnes() {
        val worst = ArrayList<Pair<Float, String>>()
        for (game in games) for (images in listOf(60, 25, 10, 5)) for (percent in listOf(25f, 45f, 70f)) for (seed in 1..6) {
            val random = Random(seed)
            val power = PowerModel()
            val still = if (seed % 2 == 0) 3f else 0f
            val shot = watch(game, percent, -1.2f + random.nextFloat() * 0.4f, images, random, still).measure(power)?.told?.firstOrNull()
            if (shot == null) {
                worst += 9f to "${game.name}, $percent %, $images images/s: nothing measured"
                continue
            }
            power.learn(shot)
            for (weaker in listOf(1f, 0.7f, 0.5f)) {
                val distance = game.distance(percent * weaker)
                if (distance < 25f) continue
                val advised = power.percentFor(Ground.GRASS, distance)
                worst += abs(advised / (percent * weaker) - 1) to
                    "${game.name}, seen $percent at $images images/s: $advised advised instead of ${percent * weaker}, rebound ${shot.rebound}"
            }
        }
        worst.sortByDescending { it.first }
        val summary = "${worst.size} cases, usual ${worst[worst.size / 2].first}, one in twenty ${worst[worst.size / 20].first}, worst: ${worst.take(5)}"
        assertTrue(summary, worst[worst.size / 2].first < 0.03f)
        assertTrue(summary, worst[worst.size / 20].first < 0.08f)
        assertTrue(summary, worst[0].first < 0.2f)
    }

    @Test
    fun tellsTheGroundsApart() {
        // Patches of grass and of something slower on the ice.
        val mixed = scene { x, y ->
            when {
                (x - 230) * (x - 230) + (y - 470) * (y - 470) < 55 * 55 -> Ground.PINK
                y in 330..400 || y > 570 -> Ground.GRASS
                else -> Ground.ICE
            }
        }
        val heavier = mapOf(Ground.ICE to 1, Ground.GRASS to 2, Ground.PINK to 4)
        val games = listOf(
            Game("drag, then a sudden stop", 9f, 1f, true, heavier = heavier) { v -> (v * 0.985f).let { if (it < 25f) 0f else it } },
            Game("both", 10f, 1f, false, heavier = heavier) { v -> v * 0.988f - 0.9f },
            Game("both, soft walls", 10f, 0.8f, true, heavier = heavier) { v -> v * 0.988f - 0.9f }
        )
        val random = Random(3)
        val off = ArrayList<Pair<Float, String>>()
        for (game in games) for (images in listOf(60, 20, 8)) repeat(4) { round ->
            val power = PowerModel()
            for (percent in listOf(55f, 30f, 75f, 40f, 90f, 25f)) {
                watch(game, percent, -1.35f + random.nextFloat() * 0.5f, images, random, scene = mixed).measure(power)?.let { power.learn(it.told) }
            }
            for (ground in heavier.keys) for (percent in listOf(15f, 30f, 60f)) {
                val advised = power.percentFor(ground, game.distance(percent, ground))
                off += abs(advised / percent - 1) to "${game.name}, $images images/s, $ground: $advised instead of $percent ($round)"
            }
        }
        off.sortByDescending { it.first }
        val summary = "${off.size} cases, usual ${off[off.size / 2].first}, one in ten ${off[off.size / 10].first}, worst ${off.take(6)}"
        assertTrue(summary, off[off.size / 2].first < 0.05f)
        assertTrue(summary, off[off.size / 10].first < 0.13f)
        assertTrue(summary, off[0].first < 0.45f)
    }

    @Test
    fun severalShotsShowTheRealScale() {
        // Even 0 % gives some speed here, and the strength is not read perfectly.
        val game = Game("offset", 9f, 1f, true, offset = 6f) { v -> v * 0.985f - 1.2f }
        val random = Random(5)
        val power = PowerModel()
        for (percent in listOf(40f, 15f, 60f, 25f, 10f)) {
            val lesson = watch(game, percent, -1.2f + random.nextFloat() * 0.4f, 30, random).measure(power)
            assertNotNull(lesson)
            assertTrue(power.learn(lesson!!.told))
        }
        val reloaded = PowerModel.load(power.save())
        for (percent in listOf(8f, 12f, 20f, 35f, 55f)) {
            val advised = reloaded.percentFor(Ground.GRASS, game.distance(percent))
            assertEquals(percent, advised, 1.2f)
        }
    }

    @Test
    fun aShotMeasuredWrongDoesNotSpoilTheOthers() {
        val game = games[3]
        fun shot(percent: Float, seed: Int) = watch(game, percent, -1.1f, 30, Random(seed)).measure(PowerModel())!!.told.single()
        val good = listOf(40f, 20f, 60f, 30f, 15f).mapIndexed { i, percent -> shot(percent, i) }
        fun wrong(s: PowerModel.Shot, faster: Float, further: Float) = PowerModel.Shot(
            s.ground, s.percent, s.speed * faster, RollLaw(s.law.level * further, s.law.shape), s.rebound, s.doubt
        )
        val mistakes = listOf(3f to 1f, 0.3f to 1f, 1f to 3f, 1f to 0.35f, 2.5f to 2.5f).map { (faster, further) -> wrong(shot(35f, 9), faster, further) }
        for ((which, mistake) in mistakes.withIndex()) for (place in 0..good.size) for (known in 3..good.size) {
            if (place > known) continue
            val power = PowerModel()
            for (s in good.take(known).toMutableList().apply { add(place, mistake) }) power.learn(s)
            for (percent in listOf(8f, 20f, 35f, 55f)) {
                val advised = power.percentFor(Ground.GRASS, game.distance(percent))
                assertEquals("mistake $which at $place among $known, $percent %", percent, advised, 1f + percent * 0.05f)
            }
        }
        // With only two shots that disagree, the last one is right as often as not, and then it must be enough.
        for ((which, mistake) in mistakes.withIndex()) {
            val power = PowerModel().apply { learn(mistake); learn(good[0]) }
            for (percent in listOf(20f, 35f, 55f)) {
                val advised = power.percentFor(Ground.GRASS, game.distance(percent))
                assertEquals("mistake $which then a good shot, $percent %", percent, advised, percent * 0.2f)
            }
        }
    }
}
